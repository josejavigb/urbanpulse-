#!/usr/bin/env node
import { parseArgs } from 'node:util';
import { join } from 'node:path';
import { Runtime } from './host.mjs';
import { runCampaign, safeReason } from './orchestrate.mjs';
import { atomicJSON } from './state.mjs';
const usage='Uso: node cli.mjs preflight|run|resume --baseline RUTA_V020 --worktree RUTA_V021 --archive E:/CARPETA';
try{
  const {values,positionals}=parseArgs({allowPositionals:true,options:{baseline:{type:'string'},worktree:{type:'string'},archive:{type:'string'},help:{type:'boolean'}}});
  if(values.help){console.log(usage);}
  else{
    if(positionals.length!==1||!['preflight','run','resume'].includes(positionals[0])||!values.baseline||!values.worktree||!values.archive)throw new Error('CLI_ARGUMENTS');
    const runtime=new Runtime(values);
    const cancel=()=>{runtime.interrupted=true;void(runtime.monitor?runtime.monitor.cancel():runtime.cancel());};
    process.on('SIGINT',cancel);process.on('SIGTERM',cancel);
    if(positionals[0]==='preflight'){
      const identity=await runtime.preflight();atomicJSON(join(runtime.destination,'preflight.json'),{checkedAt:new Date().toISOString(),identity});
      console.log('Preflight correcto. No se han ejecutado cargas.');
    }else{
      await runCampaign(runtime,positionals[0],{progress:message=>console.log(new Date().toISOString(),message)});
      console.log('33 ejecuciones conservadas y archivadas. Consultar report.json.');
    }
  }
}catch(error){console.error('Campaña detenida: '+safeReason(error));process.exitCode=2;}
