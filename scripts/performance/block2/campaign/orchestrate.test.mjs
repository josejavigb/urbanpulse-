import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, rmSync, mkdirSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { runCampaign } from './orchestrate.mjs';
import { readState,saveState } from './state.mjs';
import { MATRIX } from './policy.mjs';
function fixture(){
  const destination=mkdtempSync(join(tmpdir(),'campaign-synthetic-')),calls=[];
  const runtime={destination,env:{EXP2_CENSORED_PROTOCOL_ACCEPTED:'yes'},
    preflight:async()=>({fixture:true}),listRuns:()=>[],prepare:async()=>({before:[],profile:{}}),
    run:async b=>{calls.push(b.name);},space:async()=>{},node:async()=>{},cancel:async()=>{runtime.cancelled=true;},
    idle:async()=>{},
  };
  const hooks={watch:async()=>({check(){},async stop(){},async cancel(){}}),
    collect:async(rt,b,record,dir)=>{const result={runIds:[1,2,3].map(n=>b.name+'-r'+n),slo:'breached',dropped:30};writeFileSync(join(dir,'validated.json'),JSON.stringify(result));return result;}};
  return {runtime,calls,hooks,clean:()=>rmSync(destination,{recursive:true,force:true})};
}
test('campaña sintética completa: once invocaciones, 33 originales y SLO rojo no detiene',async()=>{
  const f=fixture();try{
    await runCampaign(f.runtime,'run',f.hooks);
    assert.deepEqual(f.calls,MATRIX.map(b=>b.name));
    const state=readState(f.runtime.destination);assert.equal(Object.values(state.batches).filter(b=>b.phase==='completed').length,11);
    await runCampaign(f.runtime,'resume',f.hooks);assert.equal(f.calls.length,11);
    assert.equal(JSON.parse(readFileSync(join(f.runtime.destination,'report.json'))).runIds.length,33);
  }finally{f.clean();}
});
test('fallo de archivo reanuda sin otra carga; corrupción posterior no se omite',async()=>{
  const f=fixture();let fail=true;
  try{
    await assert.rejects(runCampaign(f.runtime,'run',{...f.hooks,beforeArchive:()=>{if(fail)throw new Error('DISK');}}),/DISK/);
    assert.equal(f.calls.length,1);fail=false;
    await runCampaign(f.runtime,'resume',f.hooks);assert.equal(f.calls.length,11);
    writeFileSync(join(f.runtime.destination,'batches','create-closed','validated.json'),'modificado');
    await assert.rejects(runCampaign(f.runtime,'resume',f.hooks),/ARCHIVE/);
    assert.equal(f.calls.length,11);
  }finally{f.clean();}
});
test('interrupción de carga no fabrica r2/r3 ni repite la tanda silenciosamente',async()=>{
  const f=fixture();try{
    f.runtime.run=async b=>{f.calls.push(b.name);throw new Error('OOM');};
    await assert.rejects(runCampaign(f.runtime,'run',f.hooks),/OOM/);
    await assert.rejects(runCampaign(f.runtime,'resume',f.hooks),/PARTIAL_REVIEW/);
    assert.equal(f.calls.length,1);
  }finally{f.clean();}
});
test('identidad cambiada y evidencia incompleta paran antes de la siguiente tanda',async()=>{
  const f=fixture();try{
    await assert.rejects(runCampaign(f.runtime,'run',{...f.hooks,collect:async()=>{throw new Error('PROM_MISSING');}}),/PROM/);
    f.runtime.preflight=async()=>({fixture:false});
    await assert.rejects(runCampaign(f.runtime,'resume',f.hooks),/CAMPAIGN_DRIFT/);
    assert.equal(f.calls.length,1);
  }finally{f.clean();}
});
test('no se inicia con oficiales existentes ni sin aceptación; las herramientas ficticias no usan Docker',async()=>{
  const f=fixture();try{
    f.runtime.env.EXP2_CENSORED_PROTOCOL_ACCEPTED='no';
    await assert.rejects(runCampaign(f.runtime,'run',f.hooks),/ACCEPT/);
    f.runtime.env.EXP2_CENSORED_PROTOCOL_ACCEPTED='yes';f.runtime.listRuns=()=>['anterior'];
    await assert.rejects(runCampaign(f.runtime,'run',f.hooks),/OFFICIAL_RESULTS_EXIST/);assert.equal(f.calls.length,0);
  }finally{f.clean();}
});
test('regresión: la causa de la cancelación es memoria, no el exit secundario de k6',async()=>{
  const f=fixture();let alarm=false;
  try{
    f.runtime.run=async()=>{alarm=true;throw new Error('RUNNER_EXIT_137');};
    const watch=async()=>({check(){if(alarm)throw new Error('MEMORY_SUSTAINED');},async cancel(){},async stop(){}});
    await assert.rejects(runCampaign(f.runtime,'run',{...f.hooks,watch}),/MEMORY_SUSTAINED/);
    assert.equal(readState(f.runtime.destination).batches['create-closed'].error,'MEMORY_SUSTAINED');
  }finally{f.clean();}
});
test('regresión: un disco lleno al guardar el error no evita cancelar la carga',async()=>{
  const f=fixture();let cancelled=false;
  try{
    f.runtime.run=async()=>{throw new Error('OOM');};
    const watch=async()=>({check(){},async cancel(){cancelled=true;},async stop(){}});
    const save=(dir,state)=>{if(Object.values(state.batches).some(b=>b.error))throw Object.assign(new Error('ENOSPC'),{code:'ENOSPC'});saveState(dir,state);};
    await assert.rejects(runCampaign(f.runtime,'run',{...f.hooks,watch,saveState:save}),/OOM/);
    assert.equal(cancelled,true);
  }finally{f.clean();}
});
test('regresión: un fallo antes de arrancar el runner permite reanudar sin inventar una tanda parcial',async()=>{
  const f=fixture();try{
    await assert.rejects(runCampaign(f.runtime,'run',{...f.hooks,watch:async()=>{throw new Error('MONITOR_INITIAL');}}),/MONITOR_INITIAL/);
    assert.equal(f.calls.length,0);
    await runCampaign(f.runtime,'resume',f.hooks);assert.equal(f.calls.length,11);
  }finally{f.clean();}
});
