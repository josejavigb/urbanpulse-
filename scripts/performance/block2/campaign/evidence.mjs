import { POLICY, fingerprint, fail } from './policy.mjs';
import { readFileSync, writeFileSync, mkdirSync, copyFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { hashFile, files, scanFile } from './archive.mjs';
export const QUERIES = Object.freeze({
  up:'up{job="backend"}', cpu:'process_cpu_usage{job="backend"}', uptime:'process_uptime_seconds{job="backend"}',
  heap:'jvm_memory_used_bytes{job="backend",area="heap"}',
  hikariActive:'hikaricp_connections_active{job="backend"}', hikariMax:'hikaricp_connections_max{job="backend"}',
  hikariPending:'hikaricp_connections_pending{job="backend"}',
  hikariAcquire:'rate(hikaricp_connections_acquire_seconds_sum{job="backend"}[1m])/rate(hikaricp_connections_acquire_seconds_count{job="backend"}[1m])',
  gc:'rate(jvm_gc_pause_seconds_sum{job="backend"}[1m])',
  postgres:'pg_stat_activity_count{datname="urbanpulse_bench"}',
  outbox:'sli_outbox_pending{job="backend"}', outboxAge:'sli_outbox_oldest_age_seconds{job="backend"}',
});
export const REQUIRED = new Set(['up','cpu','uptime','heap','hikariActive','hikariMax','hikariPending']);
export function assessCoverage(body,start,end,required) {
  if(body?.status!=='success'||body.data?.resultType!=='matrix'||!Array.isArray(body.data.result)) fail('PROM_RESPONSE');
  const series=body.data.result;
  const usable=series.map(s=>(s.values??[]).filter(v=>Number(v[0])>=start-15&&Number(v[0])<=end+15
    &&Number.isFinite(Number(v[0]))&&Number.isFinite(Number(v[1]))));
  if(!required)return {available:usable.some(v=>v.length),series:series.length};
  if(!series.length||usable.some(v=>!v.length))fail('PROM_MISSING');
  for(const values of usable){
    const times=values.map(v=>Number(v[0])).sort((a,b)=>a-b);
    if(times[0]>start+15||times.at(-1)<end-15)fail('PROM_COVERAGE');
    for(let i=1;i<times.length;i++)if(times[i]-times[i-1]>30)fail('PROM_GAP');
  }
  return {available:true,series:series.length};
}
export function validateRuns(metas,batch,profile) {
  if(metas.length!==3||new Set(metas.map(m=>m.repetition)).size!==3||![1,2,3].every(n=>metas.some(m=>m.repetition===n))
      ||new Set(metas.map(m=>m.runId)).size!==3)fail('REPETITIONS_INCOMPLETE');
  const comparable=m=>fingerprint({machine:m.machine,versions:m.versions,containers:m.containers,backend:m.backend});
  if(new Set(metas.map(comparable)).size!==1)fail('REPETITIONS_INCOMPARABLE');
  for(const m of metas){
    if(m.experiment!=='exp2-capacity'||m.condition!==batch.condition||!m.runId||!Number.isFinite(Date.parse(m.startedAt))
        ||!Number.isFinite(Date.parse(m.endedAt))||Date.parse(m.endedAt)<=Date.parse(m.startedAt)
        ||m.git?.sha!==POLICY.sha||m.git?.dirty!==false||m.kitVersion!==POLICY.kit||m.sloVersion!=='2026-12-08'
        ||m.dataset?.fingerprint!==POLICY.dataset||fingerprint(m.parameters?.profile)!==fingerprint(profile)
        ||m.parameters?.accounts!=='volume'||fingerprint(m.parameters?.operations)!==fingerprint([batch.operation])
        ||m.backend?.profiles!=='dev,perf'||!['',null].includes(m.backend?.springApplicationJson??null)
        ||m.databaseChanges)fail('RUN_IDENTITY');
  }
}
export async function prometheus(url,query,start,end) {
  const target=new URL('/api/v1/query_range',url);
  for(const [k,v]of Object.entries({query,start,end,step:15}))target.searchParams.set(k,String(v));
  const response=await fetch(target,{signal:AbortSignal.timeout(15000),redirect:'error'});
  if(!response.ok)fail('PROM_HTTP');
  const chunks=[];let size=0;
  for await(const chunk of response.body){size+=chunk.length;if(size>16*1024**2)fail('PROM_TOO_LARGE');chunks.push(chunk);}
  try{return JSON.parse(Buffer.concat(chunks).toString('utf8'));}catch{fail('PROM_JSON');}
}

export function resourceCoverage(dir,intervals){
  const rows=readFileSync(join(dir,'resources.csv'),'utf8').trim().split(/\r?\n/).slice(1).map(line=>{
    const [time,id,service,cpu,memory,limit,pids]=line.split(',');
    if(!Number.isFinite(Date.parse(time))||![cpu,memory,limit,pids].every(v=>v!==undefined&&Number.isFinite(Number(v))))fail('RESOURCE_EVIDENCE');
    return {at:Date.parse(time)/1000,id,service};
  });
  const hosts=readFileSync(join(dir,'host.log'),'utf8').trim().split(/\r?\n/).filter(Boolean).map(line=>JSON.parse(line));
  const check=(times,i)=>{
    times=times.filter(t=>t>=i.start-10&&t<=i.end+10).sort((a,b)=>a-b);
    if(!times.length||times[0]>i.start+10||times.at(-1)<i.end-10)fail('RESOURCE_COVERAGE');
    for(let n=1;n<times.length;n++)if(times[n]-times[n-1]>30)fail('RESOURCE_GAP');
  };
  for(const i of intervals){
    for(const service of ['backend','postgres','k6'])check(rows.filter(r=>r.service===service&&(service!=='k6'||r.id===i.id)).map(r=>r.at),i);
    check(hosts.filter(h=>Number.isFinite(h.windows?.available)&&Number.isFinite(h.wsl?.available)).map(h=>h.at/1000),i);
  }
}

/** Solo se llama tras terminar el runner y el reposo. No modifica sus originales. */
export async function collect(runtime,batch,record,dir){
  const root=runtime.root,added=runtime.listRuns(batch).filter(id=>!record.before.includes(id));
  if(added.length!==3||added.some(id=>!/^\d{8}T\d{6}Z-r[123]$/.test(id)))fail('NEW_RUNS_INCOMPLETE');
  const metas=added.map(id=>JSON.parse(readFileSync(join(runtime.results(batch),id,'meta.json'),'utf8')));
  if(metas.some((m,index)=>m.runId!==added[index]))fail('RUN_FOLDER_IDENTITY');
  validateRuns(metas,batch,record.profile);
  const monitor=JSON.parse(readFileSync(join(dir,'monitor.json'),'utf8'));
  if(monitor.error||monitor.active.length||!monitor.lastSample)fail('MONITOR_INCOMPLETE');
  const loadIntervals=metas.map(meta=>{
    // meta.collect ejecuta k6 version ANTES de startedAt; no es una carga.
    const selected=monitor.intervals.filter(i=>i.start>=Date.parse(meta.startedAt)/1000&&i.end<=Date.parse(meta.endedAt)/1000);
    if(selected.length!==1||![0,99].includes(selected[0].exit)||selected[0].end<=selected[0].start)fail('K6_INTERVAL_EVIDENCE');
    return {...selected[0],runId:meta.runId};
  });
  resourceCoverage(dir,loadIntervals);
  const {verifyMetadata}=await import(pathToFileURL(join(root,'scripts/performance/block2/reference.mjs')));
  const {normalizeKitRun}=await import(pathToFileURL(join(root,'scripts/performance/block2/kit-results.mjs')));
  const {setupProblems}=await import(pathToFileURL(join(root,'scripts/performance/kit/smoke.mjs')));
  const {countCreated}=await import(pathToFileURL(join(root,'scripts/performance/block2/count-created.mjs')));
  const rows=[],growth=[];
  for(const meta of metas){
    verifyMetadata(runtime.baselineMeta.meta,meta);
    if(meta.containers?.k6?.cpus!==2||meta.containers.k6.memoryBytes!==POLICY.k6Memory)fail('K6_META_QUOTAS');
    const source=join(runtime.results(batch),meta.runId),operation=join(source,batch.operation);
    const summary=JSON.parse(readFileSync(join(operation,'summary.json'),'utf8'));
    if(setupProblems(summary).length||!Number.isFinite(summary.metrics?.['http_req_failed{operation:setup}']?.values?.rate))fail('SETUP_EVIDENCE');
    await runtime.node(['scripts/performance/kit/privacy.mjs',source],{timeout:180000});
    const levels=meta.parameters.capacity?.levels;
    if(!Array.isArray(levels)||!levels.length)fail('SCENARIOS_MISSING');
    for(const level of levels){
      const row=normalizeKitRun({meta,summary,operation:batch.operation,scenario:level.scenario});
      const completed=summary.metrics?.[`iterations{scenario:${level.scenario}}`]?.values?.count;
      if(!Number.isSafeInteger(completed)||completed<0||!Number.isSafeInteger(row.metrics.droppedIterations)||row.metrics.droppedIterations<0
          ||completed+row.metrics.droppedIterations===0)fail('SCENARIO_EVIDENCE');
      if(completed>0){
        if(!row.metrics.samples||['p50Ms','p95Ms','p99Ms','errorRate','functionalFailures'].some(k=>row.metrics[k]===null))fail('SCENARIO_HTTP_EVIDENCE');
        for(const [name,min]of [['http_req_duration',3],['http_req_failed',1],['checks',1]]){
          const thresholds=summary.metrics[`${name}{operation:${batch.operation},phase:measure,scenario:${level.scenario}}`]?.thresholds;
          if(!thresholds||Object.keys(thresholds).length<min||Object.values(thresholds).some(t=>typeof t.ok!=='boolean'))fail('SCENARIO_THRESHOLDS');
        }
      }
      rows.push(row); // Un SLO rojo o una meseta totalmente censurada se conserva.
    }
    if(batch.operation==='create_incident')growth.push({runId:meta.runId,repetition:meta.repetition,created201:await countCreated(join(operation,'samples.json.gz'))});
    const target=join(dir,'results',meta.runId);mkdirSync(join(target,batch.operation),{recursive:true});
    for(const [from,to]of [[join(source,'meta.json'),join(target,'meta.json')],
      ...['summary.json','samples.json.gz'].map(name=>[join(operation,name),join(target,batch.operation,name)])]){
      const before=hashFile(from);copyFileSync(from,to);if(hashFile(to)!==before||hashFile(from)!==before)fail('ORIGINAL_CHANGED');
    }
  }
  if(growth.length){
    const counts=(await runtime.sql('select (select count(*) from incidents), (select count(*) from duplicate_candidates)')).split('|').map(Number);
    const final=growth.find(g=>g.repetition===3);
    if(counts.length!==2||counts.some(n=>!Number.isSafeInteger(n)||n<0)||counts[0]!==10000+final.created201)fail('SQL_GROWTH_MISMATCH');
    for(const g of growth)g.derivedFinal=10000+g.created201;
    writeFileSync(join(dir,'sql-r3.json'),JSON.stringify({incidents:counts[0],duplicateCandidateRecords:counts[1],repetition:3,growth},null,2));
  }
  const start=record.startedAt/1000,end=monitor.stoppedAt;
  const coverage={};mkdirSync(join(dir,'prometheus'),{recursive:true});
  for(const [name,query]of Object.entries(QUERIES)){
    const response=await prometheus(runtime.prometheus,query,start,end);
    const checks=loadIntervals.map(i=>assessCoverage(response,i.start,i.end,REQUIRED.has(name)));
    coverage[name]=checks;
    writeFileSync(join(dir,'prometheus',name+'.json'),JSON.stringify({query,start,end,step:15,coverage:checks,response},null,2));
  }
  for(const file of files(dir))if(!file.endsWith('.gz'))scanFile(file);
  const result={schema:1,executionComplete:true,runIds:metas.map(m=>m.runId),rows,loadIntervals,coverage,
    note:'SLO y censura conservados; no certifica capacidad máxima ni causa raíz.'};
  writeFileSync(join(dir,'validated.json'),JSON.stringify(result,null,2));
  return result;
}
