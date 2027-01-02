import test from 'node:test';
import assert from 'node:assert/strict';
import { poll, Runtime } from './runtime.mjs';
import { APP_SHA } from './core.mjs';
test('poll respeta timeout sin falso éxito',async()=>{let clock=0;assert.equal(await poll(async()=>false,{timeout:10,interval:5,now:()=>clock,wait:async ms=>{clock+=ms;}}),null);});
test('poll recupera sin repeticiones posteriores',async()=>{let n=0;assert.equal(await poll(async()=>++n===2?'UP':null,{interval:0}),'UP');assert.equal(n,2);});
test('API usa token solo en memoria y rechaza redirecciones',async()=>{
 let options;const r=new Runtime('/tmp',{fetcher:async(url,o)=>{options=o;return new Response('{"id":7}',{status:201});}});
 assert.deepEqual(await r.request('/incidents',{method:'POST',token:'private',body:{title:'test'}}),{status:201,data:{id:7}});
 assert.equal(options.headers.Authorization,'Bearer private');assert.equal(options.redirect,'error');
});
test('error de preparación nunca se toma como login válido',async()=>{const r=new Runtime('/tmp',{fetcher:async()=>new Response('{}',{status:401})});await assert.rejects(r.login('operador'),/AUTH_FAILED/);});
test('API rechaza cuerpo no JSON',async()=>{const r=new Runtime('/tmp',{fetcher:async()=>new Response('html')});await assert.rejects(r.request('/x'),/API_NOT_JSON/);});
test('regression: readiness permite observar un 503 tras el timeout JDBC sin alterar Hikari',{tag:'regression'},async()=>{
 let args;
 const r=new Runtime('/tmp',{command:async(bin,a)=>{args=a;return '{"status":"DOWN"}\n503';}});
 assert.deepEqual(await r.health('external-data-service'),{status:'DOWN'});
 assert.equal(args[args.indexOf('--max-time')+1],'45');
 const curlArgs=args.slice(args.indexOf('curl')+1);
 assert.ok(!curlArgs.includes('-f')&&!curlArgs.includes('-fsS'));
 assert.equal(r.healthObservations.at(-1).httpStatus,503);
 assert.equal(r.healthObservations.at(-1).status,'DOWN');
});
test('regression: liveness acotado y error de probe quedan distinguidos de DOWN',{tag:'regression'},async()=>{
 let args;
 const r=new Runtime('/tmp',{command:async(bin,a)=>{args=a;throw Error('COMMAND_EXIT_28');}});
 assert.equal(await r.health('external-data-service','liveness'),null);
 assert.equal(args[args.indexOf('--max-time')+1],'10');
 assert.equal(r.healthObservations.at(-1).reason,'COMMAND_EXIT_28');
 assert.equal(r.healthObservations.at(-1).status,undefined);
});
test('mutación rechaza propiedad ajena antes de stop',async()=>{
 let stopped=false;const config={services:{backend:{container_name:'urbanpulse-p5-final-backend',environment:{URBANPULSE_CONTEXT_MODE:'remote',DB_URL:'jdbc:postgresql://postgres:5432/urbanpulse',SPRING_PROFILES_ACTIVE:'dev',EXTERNAL_DATA_SERVICE_KEY:'test'}},'external-data-service':{container_name:'urbanpulse-p5-final-external-data-service',environment:{EXTERNAL_DATA_SERVICE_KEY:'test'}}}};
 const r=new Runtime('/tmp',{command:async(bin,args)=>{
  if(bin==='git')return args[0]==='rev-parse'?APP_SHA:'';
  if(args.includes('config'))return JSON.stringify(config);
  if(args[0]==='ps')return 'foreign';if(args[0]==='volume')return '';
  if(args[0]==='inspect')return JSON.stringify([{Name:'/urbanpulse-p5-final-backend',Config:{Labels:{'com.docker.compose.project':'another','com.docker.compose.project.working_dir':'/tmp'}}}]);
  if(args.includes('stop'))stopped=true;return '';
 }});
 await assert.rejects(r.mutate(['stop','external-data-service']),/NOT_OWNED/);assert.equal(stopped,false);
});
