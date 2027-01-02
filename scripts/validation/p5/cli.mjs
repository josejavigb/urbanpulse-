#!/usr/bin/env node
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { resolve, join, dirname } from 'node:path';
import { existsSync, readFileSync, writeFileSync, mkdirSync, openSync, closeSync, unlinkSync, readdirSync } from 'node:fs';
import { randomUUID } from 'node:crypto';
import { APP_SHA, PROJECT, privateConfig, atomic, fail, hash, assertPaths, validationMode } from './core.mjs';
import { Runtime } from './runtime.mjs';
import { Workflow } from './workflow.mjs';
import { seal, tree, compress } from './archive.mjs';
const toolRoot=fileURLToPath(new URL('../../../',import.meta.url));
const {values}=parseArgs({options:{worktree:{type:'string'},archive:{type:'string'},'without-providers':{type:'boolean'},'without-aemet':{type:'boolean'},'diagnostics-only':{type:'boolean'},'check-selection':{type:'string'},help:{type:'boolean'}}});
if(values.help){console.log('node scripts/validation/p5/cli.mjs [--worktree RUTA_NUEVA] [--archive E:/CARPETA] [--without-providers] [--without-aemet] [--diagnostics-only | --check-selection ID_EXISTENTE]');process.exit(0);}
const controller=new AbortController();process.once('SIGINT',()=>controller.abort());
const target=resolve(values.worktree??join(toolRoot,'..','urbanpulse-p5-final-auto'));
const destination=resolve(values.archive??(process.platform==='win32'?'E:/UrbanPulse-p5-validacion-auto':join(toolRoot,'data/p5-validation-evidence')));
const runtime=new Runtime(target,{signal:controller.signal});let state,file,workflow,release,mode;
try{
 mode=validationMode(values);
 assertPaths(target,destination,toolRoot);
 if(mode.kind!=='full'&&!existsSync(join(target,'data/p5-final/auto-state.json')))fail('MODE_REQUIRES_EXISTING_STATE');
 const ownerFile=join(destination,'p5-owner.json');
 if(existsSync(destination)&&readdirSync(destination).length&&!existsSync(ownerFile))fail('ARCHIVE_NOT_OWNED');
 if(process.platform==='win32'&&!/^[Ee]:[\\/]/.test(destination))fail('ARCHIVE_E_REQUIRED');
 if(Number(process.versions.node.split('.')[0])<22)fail('NODE_22_REQUIRED');
 await runtime.command('docker',['info','--format','{{.ServerVersion}}'],{cwd:toolRoot});
 await runtime.command('tar',['--version'],{cwd:toolRoot});
 const composeVersion=await runtime.command('docker',['compose','version','--short'],{cwd:toolRoot});
 const version=composeVersion.replace(/^v/,'').split('.').map(Number);
 if(version[0]<2||version[0]===2&&(version[1]<24||version[1]===24&&version[2]<4))fail('COMPOSE_VERSION');
 if(!existsSync(target)){
  await runtime.command('git',['fetch','origin','docs/p5-integrated-validation'],{cwd:toolRoot,timeout:120000});
  await runtime.command('git',['worktree','add','--detach',target,APP_SHA],{cwd:toolRoot});
 }
 if(await runtime.command('git',['rev-parse','HEAD'])!==APP_SHA||await runtime.command('git',['status','--porcelain']))fail('WORKTREE_DRIFT');
 const data=join(target,'data/p5-final');file=join(data,'auto-state.json');const fresh=!existsSync(file);
 if(fresh&&existsSync(runtime.envFile))fail('PRIVATE_CONFIG_WITHOUT_STATE');
 mkdirSync(data,{recursive:true});
 const lock=join(data,'auto.lock');try{closeSync(openSync(lock,'wx',0o600));release=()=>unlinkSync(lock);}catch{fail('LOCK_EXISTS_REVIEW_REQUIRED');}
 if(fresh){
  privateConfig(runtime.envFile,readFileSync(join(target,'.env.example'),'utf8'));
  // El estado inicial no se confirma hasta comprobar que no existe otro stack.
  await runtime.ownership({fresh:true});
   state={schema:1,id:randomUUID(),sha:APP_SHA,target,destination,createdAt:new Date().toISOString(),cases:{},incidents:{},stopped:[],proofs:{}};atomic(file,state);
 }else{
  state=JSON.parse(readFileSync(file,'utf8'));if(state.sha!==APP_SHA||state.target!==target||state.destination!==destination)fail('STATE_DRIFT');await runtime.ownership();
  if(state.fatal&&mode.kind==='full'){state.pastFailures=[...(state.pastFailures??[]),state.fatal];delete state.fatal;}
 }
 if(mode.kind!=='full'&&state.stopped.length)fail('MODE_REQUIRES_RECOVERY');
 mkdirSync(destination,{recursive:true});
 if(existsSync(ownerFile)){const owner=JSON.parse(readFileSync(ownerFile));if(owner.id!==state.id||owner.target!==target)fail('ARCHIVE_OWNER_DRIFT');}
 else atomic(ownerFile,{id:state.id,target});
 const out=join(destination,'work',state.id+'-'+Date.now());workflow=new Workflow(runtime,state,file,out);
 if(mode.kind==='diagnostics'){
  await workflow.sourceDiagnostics({network:true});
 }else if(mode.kind==='selection'){
  await workflow.verifySelection(mode.incidentId);
 }else{
 await workflow.recover();
 // Pedir la única entrada personal antes del build largo; proveedores siguen apagados.
 const initialConfig=await runtime.config();
 if(!values['without-providers']&&!values['without-aemet']&&!initialConfig.services['external-data-service'].environment.AEMET_API_KEY){
  if(process.platform!=='win32')fail('AEMET_PROMPT_REQUIRES_WINDOWS');
  await runtime.command('powershell.exe',['-NoProfile','-ExecutionPolicy','Bypass','-File',join(toolRoot,'scripts/validation/p5/read-secret.ps1'),'-EnvFile',runtime.envFile],{interactive:true,timeout:600000});
 }
 if(!state.cases.build||state.cases.build.status!=='superado'){
  console.log('Construyendo Dockerfiles en serie; se conservara el resultado aunque falle la red.');
  if(!await workflow.check('build',async()=>{await runtime.mutate(['build'],{timeout:1800000});return {status:'superado',scope:'Dockerfiles estandar'};}))fail('BUILD_FAILED');
 }
 if(!await workflow.check('arranque',async()=>{await runtime.mutate(['up','-d','--wait'],{timeout:600000});return {status:'superado'};},{force:true}))fail('START_FAILED');
 // No reutilizar un healthUP de una ejecución anterior como salud actual.
 if(!await workflow.health())fail('HEALTH_FAILED');
 await workflow.observability();
 let config=await runtime.config();
 workflow.evidence('configuracion-publicable',{project:PROJECT,sha:APP_SHA,remote:config.services.backend.environment.URBANPULSE_CONTEXT_MODE==='remote',destination:config.services.backend.environment.URBANPULSE_DELIVERY_EXTERNAL_DATA_URL,independentDatabase:config.services['external-data-service'].environment.EXTERNAL_DATA_DB_URL,internalKeyMatches:true});
 if(!values['without-providers']){
  config=await runtime.config();const key=!!config.services['external-data-service'].environment.AEMET_API_KEY;
  let env=readFileSync(runtime.envFile,'utf8');env=env.replace(/^EXTERNAL_DATA_URBAN_ENABLED=.*$/m,'EXTERNAL_DATA_URBAN_ENABLED=true').replace(/^EXTERNAL_DATA_AEMET_ENABLED=.*$/m,'EXTERNAL_DATA_AEMET_ENABLED='+String(key&&!values['without-aemet']));writeFileSync(runtime.envFile,env,{mode:0o600});
  await runtime.mutate(['up','-d','--wait','external-data-service'],{timeout:180000});
  await workflow.providers(true,key&&!values['without-aemet']);
 }else state.cases.fuentes_municipales??={status:'pendiente',reason:'PROVIDERS_NOT_ENABLED'};
 state.cases.aemet_ingesta??={status:'pendiente',reason:'KEY_OR_PROVIDER_NOT_AVAILABLE'};
 await workflow.sourceDiagnostics();
 await workflow.business();
 for(const name of ['historia_visual','panel_distritos_0_1_N','ui_movil','aws'])state.cases[name]??={status:'pendiente',reason:'HUMAN_OR_DEPLOYMENT_CHECK'};
 state.cases.proveedor_caido??={status:'pendiente',reason:'NO_PROVOKED_PROVIDER_OUTAGE_USE_EXISTING_HTTP_TESTS'};
 }
}catch(e){
 const reason=/^[A-Z0-9_]+$/.test(e.message)?e.message:'INFRASTRUCTURE_OR_CONTRACT_FAILED';
 console.error('Detenido: '+reason);if(state){state.fatal={at:new Date().toISOString(),reason};atomic(file,state);}process.exitCode=2;
}finally{
 if(workflow){
  try{if(mode.kind!=='diagnostics')await workflow.recover();}catch{state.cases.limpieza={status:'fallido',reason:'OWNED_SERVICE_RECOVERY_FAILED'};process.exitCode=2;}
  try{
   for(const name of ['build','arranque','salud','observabilidad','fuentes_municipales','aemet_ingesta','alta_contexto','weather_visible_api','servicio_recuperacion','base_externa_recuperacion','reinicio_backend_pendiente','distritos_paginados','distritos_sincronizados','seleccion_conservada','historia_visual','panel_distritos_0_1_N','ui_movil','aws'])state.cases[name]??={status:'pendiente',reason:'DEPENDENCY_OR_HUMAN_CHECK'};
   state.updatedAt=new Date().toISOString();atomic(file,state);
   workflow.evidence('report',{schema:1,applicationSha:APP_SHA,toolSha:await runtime.command('git',['rev-parse','HEAD'],{cwd:toolRoot,recovery:true}),toolDirty:!!await runtime.command('git',['status','--porcelain'],{cwd:toolRoot,recovery:true}),toolFiles:tree(join(toolRoot,'scripts/validation/p5')).map(p=>({name:p.slice(toolRoot.length),sha256:hash(p)})),id:state.id,cases:state.cases,healthProbes:runtime.healthObservations,fatal:state.fatal??null,note:'Validacion funcional, no medicion de rendimiento. Pendiente/fixtures no son fuente real.'});
   const report=JSON.parse(readFileSync(join(workflow.out,'report.json')));writeFileSync(join(workflow.out,'report.md'),'# Validacion P5\n\n'+Object.entries(report.cases).map(([k,v])=>`- ${k}: ${v.status} (${v.reason??v.scope??''})`).join('\n'));
   const archive=join(destination,'archives',state.id+'-'+Date.now());seal(workflow.out,archive);
   await compress(runtime,archive);
   atomic(archive+'.sha256.json',{sha256:hash(archive+'.tar.gz')});console.log('Evidencias privadas: '+archive+'.tar.gz');
  }catch{console.error('EVIDENCE_INCOMPLETE: originales conservados, no publicar.');process.exitCode=2;}
 }
 try{release?.();}catch{process.exitCode=2;}
}
