import { POLICY, fail } from './policy.mjs';
import { spawn } from 'node:child_process';
import { appendFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
export function ownedEvent(e){
  const a=e.Actor?.Attributes;
  if(a?.['com.docker.compose.project']!==POLICY.project)return null;
  const service=a['com.docker.compose.service'];if(!service)return null;
  return {action:e.Action||e.status,id:e.Actor.ID,service,at:Number(e.timeNano)/1e9||e.time,
    exit:a.exitCode===undefined?null:Number(a.exitCode)};
}
export class Guard {
  constructor() { this.last = null; this.bad = 0; this.since = new Map(); }
  failure(at) {
    this.since.clear();
    if (++this.bad >= 3) fail('MONITOR_FAILED');
    if (this.last !== null && at - this.last > POLICY.maximumGapMs) fail('MONITOR_GAP');
  }
  observe(s) {
    if (this.last !== null && (s.at < this.last || s.at - this.last > POLICY.maximumGapMs)) fail('MONITOR_GAP');
    if (s.oom) fail('OOM');
    if (![s.windowsAvailable, s.wslAvailable].every(n => Number.isFinite(n) && n >= 0)) fail('HOST_EVIDENCE');
    if(!Array.isArray(s.containers)||s.containers.some(c=>typeof c.id!=='string'||!c.id
      ||!Number.isFinite(c.memory)||!Number.isFinite(c.limit)||c.limit<=0))fail('CONTAINER_EVIDENCE');
    this.last = s.at; this.bad = 0;
    const active = new Set();
    const check = (key, bad) => {
      active.add(key);
      if (!bad) this.since.delete(key);
      else if (!this.since.has(key)) this.since.set(key, s.at);
      else if (s.at - this.since.get(key) >= POLICY.sustainedMs) fail('MEMORY_SUSTAINED');
    };
    check('windows', s.windowsAvailable < POLICY.availableMinimum);
    check('wsl', s.wslAvailable < POLICY.availableMinimum);
    for (const c of s.containers) {
      check(c.id, c.memory / c.limit >= POLICY.memoryFraction);
    }
    for (const k of this.since.keys()) if (!active.has(k)) this.since.delete(k);
  }
}

/** Observa desde antes del runner. Los eventos permiten conservar OOM tras --rm. */
export async function watch(runtime,dir,{spawnEvents=spawn,schedule=setTimeout,clearScheduled=clearTimeout,now=Date.now}={}){
  const guard=new Guard(),active=new Map(),intervals=[],owned=new Set();
  let stopping=false,error=null,timer=null,busy=null,pending='',lastSample=null;
  const record=event=>appendFileSync(join(dir,'events.log'),JSON.stringify(event)+'\n');
  writeFileSync(join(dir,'resources.csv'),'timestamp,id,service,cpu_percent,memory_bytes,limit_bytes,pids\n');
  writeFileSync(join(dir,'host.log'),'');writeFileSync(join(dir,'events.log'),'');
  const alarm=e=>{if(!error&&!stopping){error=e;try{record({error:e.message,at:Date.now()/1000});}catch{}void runtime.cancel([...active.keys()]).catch(()=>{});}};
  const child=spawnEvents('docker',['events','--since',String(Math.floor(Date.now()/1000)),
    '--filter',`label=com.docker.compose.project=${POLICY.project}`,'--format','{{json .}}'],
    {env:runtime.env,windowsHide:true,stdio:['ignore','pipe','pipe']});
  child.stdout.on('data',data=>{
    pending+=data.toString();if(pending.length>1024*1024){alarm(new Error('EVENTS_LIMIT'));return;}
    let index;
    while((index=pending.indexOf('\n'))!==-1){
      const line=pending.slice(0,index);pending=pending.slice(index+1);if(!line.trim())continue;
      try{
        const event=ownedEvent(JSON.parse(line));if(!event)continue;
        const {id,service}=event;
        record(event);
        if(event.action==='oom')alarm(new Error('OOM'));
        if(service!=='k6'&&event.action==='die'&&active.size)alarm(new Error('SERVICE_DURING_LOAD'));
        if(service==='k6'){
          if(event.action==='create')owned.add(id);
          if(event.action==='start'){
            if(!owned.has(id))alarm(new Error('K6_OWNERSHIP'));
            active.set(id,event.at);
          }
          if(event.action==='die'){
            if(active.has(id))intervals.push({id,start:active.get(id),end:event.at,exit:event.exit});
            active.delete(id);
          }
        }
      }catch(e){alarm(new Error(e.code?'EVENTS_IO':'EVENTS_JSON'));}
    }
  });
  child.on('error',()=>alarm(new Error('EVENTS_START')));
  child.stderr.on('data',()=>{});
  child.on('close',()=>{if(!stopping)alarm(new Error('EVENTS_CLOSED'));});
  const tick=async()=>{
    try{
      const sample=await runtime.sample();guard.observe(sample);lastSample=sample.at;
      for(const c of sample.containers)appendFileSync(join(dir,'resources.csv'),
        `${new Date(sample.at).toISOString()},${c.id},${c.service},${c.cpu},${c.memory},${c.limit},${c.pids}\n`);
      appendFileSync(join(dir,'host.log'),JSON.stringify({at:sample.at,...sample.host})+'\n');
      if(sample.containers.some(c=>c.service==='k6'&&active.has(c.id))&&!sample.containers.some(c=>c.service==='backend'))alarm(new Error('BACKEND_MISSING'));
    }catch(e){try{if(e.code)throw new Error('EVIDENCE_IO');if(/QUOTAS|OOM|NO_CONTAINERS|MEMORY_SUSTAINED|MONITOR_GAP/.test(e.message))throw e;guard.failure(now());record({sampleFailure:e.message,at:now()/1000});}catch(fatal){alarm(fatal);}}
    if(!stopping&&!error)timer=schedule(()=>{busy=tick();},POLICY.pollMs);
  };
  busy=tick();await busy;
  if(lastSample===null&&!error)alarm(new Error('MONITOR_INITIAL'));
  const check=()=>{if(error)throw error;if(runtime.interrupted)fail('INTERRUPTED');};
  return {
    check,
    async stop(){stopping=true;clearScheduled(timer);if(busy)await busy;child.kill();
      const evidence={schema:1,intervals,active:[...active.keys()],lastSample,stoppedAt:Date.now()/1000,error:error?.message??null};
      writeFileSync(join(dir,'monitor.json'),JSON.stringify(evidence,null,2));return evidence;},
    cancel:()=>runtime.cancel([...active.keys()]),
  };
}
