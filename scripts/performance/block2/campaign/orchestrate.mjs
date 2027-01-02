import { mkdirSync, existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { randomUUID } from 'node:crypto';
import { MATRIX, fingerprint, fail } from './policy.mjs';
import { lock, readState, saveState, atomicJSON } from './state.mjs';
import { archive, verifyArchive, files, hashFile } from './archive.mjs';
import { watch } from './monitor.mjs';
import { collect } from './evidence.mjs';
export const safeReason=e=>['ENOSPC','EIO','EROFS','EACCES','EPERM','ENOMEM'].includes(e?.code)?'INFRA_'+e.code
  :/^[A-Z][A-Z0-9_]*$/.test(e?.message??'')?e.message:'EVIDENCE_OR_COMMAND_FAILED';
const bundleHash=(dir,archived=false)=>fingerprint(files(dir).filter(f=>!archived||relative(dir,f)!=='SHA256SUMS').map(f=>[relative(dir,f),hashFile(f)]));
export async function runCampaign(runtime,mode,hooks={}){
  if(runtime.env.EXP2_CENSORED_PROTOCOL_ACCEPTED!=='yes')fail('ACCEPT_CENSORED_PROTOCOL');
  const release=lock(runtime.destination);let state=null,current=null,monitor=null;
  const save=()=>(hooks.saveState??saveState)(runtime.destination,state);
  try{
    const identity=await runtime.preflight();runtime.identity=identity;
    const id=fingerprint(identity);state=readState(runtime.destination);
    if(mode==='run'){
      if(state)fail('CAMPAIGN_EXISTS_USE_RESUME');
      if(MATRIX.some(b=>runtime.listRuns(b).length))fail('OFFICIAL_RESULTS_EXIST');
      state={schema:1,fingerprint:id,identity,createdAt:new Date().toISOString(),batches:{}};save();
    }else if(mode!=='resume'||!state)fail('STATE_REQUIRED');
    if(state.fingerprint!==id||fingerprint(state.identity)!==id)fail('CAMPAIGN_DRIFT');
    mkdirSync(join(runtime.destination,'work'),{recursive:true});mkdirSync(join(runtime.destination,'batches'),{recursive:true});
    for(const batch of MATRIX){
      current=batch.name;let record=state.batches[current];
      if(record?.phase==='completed'){
        if(verifyArchive(record.archive)!==record.archiveHash)fail('ARCHIVE_CHANGED');continue;
      }
      if(record&& !['preparing','archiving'].includes(record.phase))fail('PARTIAL_REVIEW_REQUIRED');
      if(!record||record.phase==='preparing'){
        const work=join(runtime.destination,'work',current+'-'+randomUUID());mkdirSync(work);
        record={phase:'preparing',work,startedAt:Date.now(),attempts:[...(record?.attempts??[]),...(record?[record.work]:[])]};
        state.batches[current]=record;save();
        const prepared=await runtime.prepare(batch,work);Object.assign(record,prepared);save();
        monitor=await (hooks.watch??watch)(runtime,work);runtime.monitor=monitor;monitor.check();
        record.phase='running';save();
        hooks.progress?.(`${current}: runner congelado, tres repeticiones`);
        try{await runtime.run(batch,work);}catch(error){monitor.check();throw error;}
        monitor.check();record.phase='validating';save();
        await runtime.idle();monitor.check();await monitor.stop();monitor.check();monitor=null;runtime.monitor=null;
        const result=await (hooks.collect??collect)(runtime,batch,record,work);
        if(result.runIds?.length!==3||new Set(result.runIds).size!==3)fail('VALIDATED_RUN_IDS');
        record.runIds=result.runIds;record.readyHash=bundleHash(work);record.archive=join(runtime.destination,'batches',current);
        record.phase='archiving';save();
      }
      if(bundleHash(record.work)!==record.readyHash)fail('WORK_EVIDENCE_CHANGED');
      await runtime.space();await hooks.beforeArchive?.(batch);
      if(!existsSync(record.archive)){
        const temporary=record.archive+'.partial-'+randomUUID();
        archive(record.work,temporary);renameSync(temporary,record.archive);
      }
      const archiveHash=verifyArchive(record.archive);
      if(bundleHash(record.archive,true)!==record.readyHash)fail('ARCHIVE_SOURCE_MISMATCH');
      // Un cierre entre rename y checkpoint puede recuperar el archivo ya completo.
      if(bundleHash(record.work)!==record.readyHash)fail('WORK_EVIDENCE_CHANGED');
      const validated=JSON.parse(readFileSync(join(record.archive,'validated.json'),'utf8'));
      if(fingerprint(validated.runIds)!==fingerprint(record.runIds))fail('ARCHIVE_RUNS_CHANGED');
      record.archiveHash=archiveHash;record.phase='completed';record.completedAt=new Date().toISOString();delete record.error;save();
      hooks.progress?.(`${current}: archivada y verificada`);
    }
    const runIds=MATRIX.flatMap(b=>state.batches[b.name].runIds);
    if(runIds.length!==33||new Set(runIds).size!==33)fail('CAMPAIGN_RUN_IDS');
    const report={schema:1,executionComplete:true,runIds,batches:MATRIX.map(b=>({name:b.name,...state.batches[b.name]})),
      note:'Originales conservados. Revisar resultados y censura; no certifica capacidad máxima.'};
    atomicJSON(join(runtime.destination,'report.json'),report);return report;
  }catch(error){
    if(monitor){await monitor.cancel().catch(()=>{});await monitor.stop().catch(()=>{});runtime.monitor=null;}
    if(state?.batches[current]){state.batches[current].error=safeReason(error);state.batches[current].stoppedAt=new Date().toISOString();try{save();}catch{}}
    throw error;
  }finally{release();}
}
