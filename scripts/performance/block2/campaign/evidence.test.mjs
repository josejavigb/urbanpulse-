import { test } from 'node:test';
import assert from 'node:assert/strict';
import { assessCoverage, validateRuns,collect } from './evidence.mjs';
import { POLICY } from './policy.mjs';
import { mkdtempSync,mkdirSync,writeFileSync,readFileSync,rmSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { gzipSync } from 'node:zlib';
import { fileURLToPath } from 'node:url';
import { files } from './archive.mjs';
import { checkFile } from '../../kit/privacy.mjs';
test('series vacías, NaN, huecos y falta de cobertura no son cero', () => {
  const response = values => ({ status: 'success', data: { resultType: 'matrix', result: [{ metric: {}, values }] } });
  assert.doesNotThrow(() => assessCoverage(response([[0,'1'],[15,'1'],[30,'1']]),0,30,true));
  for (const data of [response([]), response([[0,'NaN']]), response([[0,'1'],[45,'1']]), response([[20,'1'],[30,'1']])])
    assert.throws(() => assessCoverage(data,0,45,true), /PROM/);
  assert.equal(assessCoverage(response([]),0,30,false).available, false);
});
function originals(){
  const dir=mkdtempSync(join(tmpdir(),'real-helpers-synthetic-')),work=join(dir,'bundle'),resultRoot=join(dir,'originals');mkdirSync(work);mkdirSync(resultRoot);
  const start=Date.parse('2026-12-30T00:00:00Z')/1000,batch={condition:'synthetic',operation:'create_incident'},profile={operation:'create',rate:10};
  const base={git:{sha:POLICY.baseline,dirty:false},kitVersion:'1.0.0',sloVersion:'2026-12-08',
    dataset:{fingerprint:POLICY.dataset,size:10000,seed:42,scriptVersion:'2',referenceDate:'2026-11-01',verifiedAt:'2026-12-29T00:00:00Z',flywayVersion:'synthetic',tableCounts:{incidents:10000}},
    machine:{id:'synthetic',cpus:8,memoryBytes:16*1024**3},versions:{java:'17-fixture',postgres:'16-fixture',k6:'1.2.2-fixture'},
    containers:{'urbanpulse-backend':{cpus:2,memoryBytes:POLICY.appMemory,image:'synthetic'},'urbanpulse-db':{cpus:2,memoryBytes:POLICY.appMemory,image:'synthetic'},k6:{cpus:2,memoryBytes:POLICY.k6Memory}},
    backend:{profiles:'dev,perf',springApplicationJson:null}};
  const ids=[],intervals=[],resources=['timestamp,id,service,cpu_percent,memory_bytes,limit_bytes,pids'],hosts=[];
  for(let n=1;n<=3;n++){
    const at=start+(n-1)*240,id=`20261230T000${n}00Z-r${n}`,scenario='capacity_0_measure';ids.push(id);
    const meta={...base,schema:1,kitVersion:POLICY.kit,git:{sha:POLICY.sha,dirty:false,tag:'v0.2.1'},
      experiment:'exp2-capacity',condition:batch.condition,runId:id,repetition:n,
      startedAt:new Date((at+10)*1000).toISOString(),endedAt:new Date((at+175)*1000).toISOString(),
      parameters:{accounts:'volume',operations:[batch.operation],profile,capacity:{levels:[{scenario,load:10,loadUnit:'iterations/s',measureSeconds:120}]}}};
    const metrics={'http_req_failed{operation:setup}':{values:{rate:0}}};
    for(const [name,values,thresholds]of [
      ['http_req_duration',{count:120,med:900,'p(95)':2000,'p(99)':3000},{p50:{ok:false},p95:{ok:false},p99:{ok:false}}],
      ['http_req_failed',{rate:0},{error:{ok:true}}],['checks',{passes:120,fails:0,rate:1},{functional:{ok:true}}]])
      metrics[`${name}{operation:${batch.operation},phase:measure,scenario:${scenario}}`]={values,thresholds};
    metrics[`iterations{scenario:${scenario}}`]={values:{count:120}};metrics[`dropped_iterations{scenario:${scenario}}`]={values:{count:30}};
    const op=join(resultRoot,id,batch.operation);mkdirSync(op,{recursive:true});writeFileSync(join(resultRoot,id,'meta.json'),JSON.stringify(meta));writeFileSync(join(op,'summary.json'),JSON.stringify({metrics}));
    const points=Array.from({length:130},(_,i)=>JSON.stringify({type:'Point',metric:'http_reqs',data:{value:1,time:new Date((at+20+i)*1000).toISOString(),tags:{operation:batch.operation,status:'201',phase:i<10?'warmup':'measure',name:'/api/v1/incidents'}}}));
    writeFileSync(join(op,'samples.json.gz'),gzipSync(points.join('\n')+'\n'));
    intervals.push({id:`version${n}`,start:at,end:at+2,exit:0},{id:`load${n}`,start:at+20,end:at+170,exit:99});
    for(let t=at+20;t<=at+170;t+=5){
      for(const service of ['backend','postgres','k6'])resources.push(`${new Date(t*1000).toISOString()},${service==='k6'?'load'+n:service},${service},200,100,1000,3`);
      hosts.push(JSON.stringify({at:t*1000,windows:{available:1024**3},wsl:{available:1024**3}}));
    }
  }
  writeFileSync(join(work,'resources.csv'),resources.join('\n')+'\n');writeFileSync(join(work,'host.log'),hosts.join('\n')+'\n');
  writeFileSync(join(work,'monitor.json'),JSON.stringify({intervals,active:[],lastSample:(start+720)*1000,stoppedAt:start+720,error:null}));
  const runtime={root:fileURLToPath(new URL('../../../../',import.meta.url)),prometheus:'http://synthetic.invalid',baselineMeta:{meta:base},
    listRuns:()=>ids,results:()=>resultRoot,sql:async()=> '10130|42',
    node:async args=>{assert.equal(args[0],'scripts/performance/kit/privacy.mjs');for(const f of files(args[1]).filter(p=>/summary.json$|samples.json.gz$/.test(p)))assert.deepEqual(await checkFile(f),[]);}};
  const oldFetch=globalThis.fetch;
  globalThis.fetch=async url=>{
    const query=new URL(url).searchParams.get('query');
    const values=intervals.filter(i=>i.id.startsWith('load')).flatMap(i=>Array.from({length:11},(_,n)=>[i.start+n*15,'1']));
    const result=query.includes('jvm_gc')?[]:[{metric:{},values}];
    return new Response(JSON.stringify({status:'success',data:{resultType:'matrix',result}}),{status:200});
  };
  return {dir,work,resultRoot,runtime,batch,record:{before:[],profile,startedAt:start*1000},
    clean(){globalThis.fetch=oldFetch;rmSync(dir,{recursive:true,force:true});}};
}
test('recoge tres originales sintéticos con helpers reales, excluye k6 version, conserva SLO/censura y SQL solo r3',async()=>{
  const f=originals();try{
    const result=await collect(f.runtime,f.batch,f.record,f.work);
    assert.equal(result.loadIntervals.length,3);assert.equal(result.rows.length,3);
    assert.ok(result.rows.every(row=>row.sloStatus==='breached'&&row.metrics.droppedIterations===30));
    const sql=JSON.parse(readFileSync(join(f.work,'sql-r3.json')));
    assert.equal(sql.incidents,10130);assert.equal(sql.duplicateCandidateRecords,42);
    assert.deepEqual(sql.growth.map(g=>g.created201),[130,130,130]);
    assert.equal(result.coverage.gc[0].available,false);
  }finally{f.clean();}
});
test('SQL discordante, gzip roto y falta de recursos impiden certificar una tanda',async()=>{
  for(const kind of ['sql','gzip','resources']){
    const f=originals();try{
      if(kind==='sql')f.runtime.sql=async()=> '10131|42';
      if(kind==='gzip')writeFileSync(join(f.resultRoot,f.runtime.listRuns()[0],f.batch.operation,'samples.json.gz'),'roto');
      if(kind==='resources')writeFileSync(join(f.work,'resources.csv'),'timestamp,id,service,cpu_percent,memory_bytes,limit_bytes,pids\n');
      await assert.rejects(collect(f.runtime,f.batch,f.record,f.work));
    }finally{f.clean();}
  }
});
test('una meseta sin respuestas pero con descartes se conserva sin fabricar latencias',async()=>{
  const f=originals();try{
    for(const id of f.runtime.listRuns()){
      const path=join(f.resultRoot,id,f.batch.operation,'summary.json'),s=JSON.parse(readFileSync(path));
      for(const key of Object.keys(s.metrics))if(key.includes('phase:measure'))delete s.metrics[key];
      s.metrics['iterations{scenario:capacity_0_measure}'].values.count=0;
      s.metrics['dropped_iterations{scenario:capacity_0_measure}'].values.count=150;
      writeFileSync(path,JSON.stringify(s));
    }
    const r=await collect(f.runtime,f.batch,f.record,f.work);
    assert.ok(r.rows.every(row=>row.metrics.p95Ms===null&&row.metrics.droppedIterations===150&&row.sloStatus==='notVerifiable'));
  }finally{f.clean();}
});
test('Prometheus sin CPU obligatoria y resumen incompleto con respuestas detienen',async()=>{
  for(const kind of ['prometheus','summary']){
    const f=originals();try{
      if(kind==='prometheus'){
        const previous=globalThis.fetch;globalThis.fetch=async url=>new URL(url).searchParams.get('query').startsWith('process_cpu')
          ?new Response(JSON.stringify({status:'success',data:{resultType:'matrix',result:[]}})):previous(url);
      }else{
        const path=join(f.resultRoot,f.runtime.listRuns()[0],f.batch.operation,'summary.json'),s=JSON.parse(readFileSync(path));
        delete s.metrics['checks{operation:create_incident,phase:measure,scenario:capacity_0_measure}'];writeFileSync(path,JSON.stringify(s));
      }
      await assert.rejects(collect(f.runtime,f.batch,f.record,f.work),kind==='prometheus'?/PROM/:/SCENARIO/);
    }finally{f.clean();}
  }
});
test('tres repeticiones distintas con SLO rojo siguen siendo ejecuciones completas', () => {
  const rows = [1,2,3].map(n => ({ runId:`run-r${n}`, repetition:n, experiment:'exp2-capacity', condition:'test',
    startedAt:'2026-01-01T00:00:00Z', endedAt:'2026-01-01T00:03:00Z', git:{sha:POLICY.sha,dirty:false},
    kitVersion:POLICY.kit, sloVersion:'2026-12-08', dataset:{fingerprint:POLICY.dataset},
    parameters:{profile:{rate:320},accounts:'volume',operations:['incident_map']},backend:{profiles:'dev,perf',springApplicationJson:''},
    machine:{id:'same'},versions:{java:'same'},containers:{same:true} }));
  assert.doesNotThrow(() => validateRuns(rows,{condition:'test',operation:'incident_map'}, {rate:320}));
  assert.throws(() => validateRuns(rows.slice(0,2),{condition:'test',operation:'incident_map'}, {rate:320}), /REPETITIONS/);
  rows[2].repetition=1;
  assert.throws(() => validateRuns(rows,{condition:'test',operation:'incident_map'}, {rate:320}), /REPETITIONS/);
});
