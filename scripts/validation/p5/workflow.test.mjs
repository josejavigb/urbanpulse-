import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, writeFileSync, symlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { Workflow, weatherValid } from './workflow.mjs';
import { seal } from './archive.mjs';
function fixture(runtime={}){const dir=mkdtempSync(join(tmpdir(),'p5-workflow-'));const state={id:'test',cases:{},incidents:{},stopped:[],proofs:{}};return new Workflow(runtime,state,join(dir,'state.json'),join(dir,'out'),{timeout:0});}
test('alta incierta conserva intent y nunca repite POST',async()=>{
 let posts=0;const w=fixture({login:async()=> 'secret',request:async(path,o)=>{
  if(path==='/categories')return {status:200,data:[{id:1}]};
  if(path==='/incidents'){posts++;throw Error('NETWORK');}
  return {status:200,data:{items:[],nextPageToken:null}};
 }});
 await assert.rejects(w.create('first'));await assert.rejects(w.create('first'),/AMBIGUOUS/);assert.equal(posts,1);assert.ok(w.s.incidents.first.title);
});
test('alta incierta reconciliada reutiliza identidad',async()=>{
 const w=fixture({login:async()=> 'secret',request:async()=>({status:200,data:{items:[{id:8,title:'own'}],nextPageToken:null}})});
 w.s.incidents.first={title:'own'};assert.equal(await w.create('first'),8);assert.equal(w.s.incidents.first.id,8);
});
test('fallo y posterior éxito conservan historial',async()=>{
 const w=fixture();assert.equal(await w.check('x',async()=>{throw Error('HTTP_FAILED');}),false);
 assert.equal(await w.check('x',async()=>({status:'superado'})),true);assert.equal(w.s.cases.x.history[0].reason,'HTTP_FAILED');
 assert.equal(await w.check('x',async()=>{throw Error('SHOULD_NOT_RUN');}),true);
});
test('precondición ausente queda pendiente, nunca superada',async()=>{const w=fixture();await w.check('x',async()=>null);assert.equal(w.s.cases.x.status,'pendiente');});
test('regression: revalidar salud conserva el estado anterior en historial',{tag:'regression'},async()=>{
 const w=fixture();await w.check('salud',async()=>({status:'superado'}));
 assert.equal(await w.check('salud',async()=>({status:'fallido',reason:'HEALTH_FAILED'}),{force:true}),false);
 assert.equal(w.s.cases.salud.history[0].status,'superado');
});
test('interrupción guarda resultado y detiene los casos siguientes',async()=>{
 const controller=new AbortController();const w=fixture({signal:controller.signal});controller.abort();
 await assert.rejects(w.check('x',async()=>null),/INTERRUPTED/);assert.equal(w.s.cases.x.status,'pendiente');
});
test('recuperación solo arranca servicios registrados propios',async()=>{
 const calls=[],w=fixture({mutate:async(args,options)=>calls.push([args,options])});w.s.stopped=['external-data-db'];await w.recover();assert.deepEqual(calls,[[['start','external-data-db'],{recovery:true}]]);assert.deepEqual(w.s.stopped,[]);
});
test('fallo recuperando no borra el servicio pendiente',async()=>{const w=fixture({mutate:async()=>{throw Error('DOCKER');}});w.s.stopped=['external-data-db'];await assert.rejects(w.recover());assert.equal(w.s.stopped.length,1);});
test('weather ausente necesita código explícito',()=>{assert.equal(weatherValid({weather:null}),false);assert.equal(weatherValid({weather:null,weatherCode:'NO_DATA'}),true);});
test('selección manual se conserva en caída sin crear ni seleccionar por API',async()=>{
 const calls=[],snapshot={incidentId:4,selectedAsset:{externalId:'10003',source:'BUS_STOPS'}};
 const w=fixture({login:async()=> 'secret',request:async(path,o)=>{assert.equal(o.method,undefined);return {status:200,data:snapshot};},mutate:async args=>calls.push(args),health:async()=>({status:'UP'}),sql:async()=> '1'});
 await w.verifySelection(4);assert.equal(w.s.cases.seleccion_conservada.status,'superado');
 assert.deepEqual(calls,[['stop','external-data-service'],['start','external-data-service']]);assert.deepEqual(w.s.incidents,{});
});
test('foto seleccionada alterada falla y recupera servicio propio',async()=>{
 let reads=0;const calls=[],w=fixture({login:async()=> 'secret',request:async()=>({status:200,data:{incidentId:4,selectedAsset:{externalId:++reads===1?'10003':'other',source:'BUS_STOPS'}}}),mutate:async args=>calls.push(args)});
 await w.verifySelection(4);assert.equal(w.s.cases.seleccion_conservada.status,'fallido');
 assert.equal(w.s.cases.seleccion_conservada.reason,'SELECTED_PHOTO_CHANGED');assert.deepEqual(calls,[['stop','external-data-service'],['start','external-data-service']]);
});
test('sin selección previa la comprobación dirigida no provoca ninguna caída',async()=>{
 let stops=0;const w=fixture({login:async()=> 'secret',request:async()=>({status:200,data:{incidentId:4,selectedAsset:null}}),mutate:async()=>{stops++;}});
 await w.verifySelection(4);assert.equal(w.s.cases.seleccion_conservada.status,'pendiente');assert.equal(stops,0);
});
test('reanudación de selección no sobrescribe la foto base ya guardada',async()=>{
 let stopped=false;const w=fixture({login:async()=> 'secret',request:async()=>({status:200,data:{incidentId:4,selectedAsset:{externalId:'10003',source:'BUS_STOPS'}}}),mutate:async()=>{stopped=true;}});
 w.s.selectionVerification={incidentId:4,hash:'prior-hash'};
 await w.verifySelection(4);assert.equal(w.s.cases.seleccion_conservada.reason,'SELECTION_BASELINE_CHANGED');assert.equal(stopped,false);assert.equal(w.s.selectionVerification.hash,'prior-hash');
});
test('regression: paginación completa se acredita aunque espere el sincronizador horario',{tag:'regression'},async()=>{
 const w=fixture({compose:async args=>JSON.stringify({version:'v1',items:[{externalId:'110',name:'CENTRO',version:'v1'}],nextPageToken:null}),sql:async()=>''});
 await w.districts();
 assert.equal(w.s.cases.distritos_paginados.status,'superado');
 assert.equal(w.s.cases.distritos_sincronizados.status,'pendiente');
 assert.equal(w.s.cases.distritos_sincronizados.reason,'WAITING_SCHEDULED_SYNC');
 assert.equal(w.s.districtCatalog.entries,1);
});
test('regression: reanudar sincronización no repite páginas acreditadas ni inventa éxito',{tag:'regression'},async()=>{
 let calls=0;const w=fixture({compose:async()=>{calls++;throw Error('SHOULD_NOT_RUN');},sql:async()=> 'v1'});
 w.s.cases.distritos_paginados={status:'superado'};w.s.districtCatalog={version:'v1',entries:11,pages:6};
 await w.districts();assert.equal(calls,0);assert.equal(w.s.cases.distritos_sincronizados.status,'superado');
});
test('diagnóstico de fuentes es solo lectura y no archiva configuración privada',async()=>{
 const sql=[],w=fixture({sql:async(service,query)=>{sql.push(query);return query.includes('weather_observations')?'{"observations":10,"recent_observations":0}':'[]';},config:async()=>({services:{'external-data-service':{environment:{AEMET_API_KEY:'sensitive-value',EXTERNAL_DATA_AEMET_ENABLED:'true',EXTERNAL_DATA_AEMET_STATIONS:'6175X'}}}}),compose:async()=> 'external_data_weather_rejected_rows_total 0\nother_metric 1'});
 await w.sourceDiagnostics();
 const files=(await import('node:fs')).readdirSync(w.out);const text=readFileSync(join(w.out,files[0]),'utf8'),result=JSON.parse(text);
 assert.equal(result.queries.weather.observations,10);assert.equal(result.queries.weather.recent_observations,0);
 assert.equal(result.settings.aemetKeyPresent,true);assert.ok(!text.includes('sensitive-value'));assert.ok(!text.includes('AEMET_API_KEY'));
 assert.ok(sql.every(query=>query.startsWith('select ')));assert.deepEqual(result.metrics,['external_data_weather_rejected_rows_total 0']);
});
test('diagnóstico dirigido de red solo usa HEAD público sin autenticación ni llamadas de API',async()=>{
 const calls=[],w=fixture({sql:async()=> '[]',config:async()=>({services:{'external-data-service':{environment:{AEMET_API_KEY:'private-value'}}}}),compose:async args=>{calls.push(args);return args.includes('sh')?'200|0.01|0.02|0.03|0.04|0\n0':'';}});
 await w.sourceDiagnostics({network:true});
 const files=(await import('node:fs')).readdirSync(w.out),result=JSON.parse(readFileSync(join(w.out,files[0]),'utf8'));
 assert.equal(result.publicNetwork.exitCode,0);assert.equal(result.publicNetwork.httpStatus,200);
 const command=calls.find(args=>args.includes('sh')).at(-1);
 assert.match(command,/curl -sS -I/);assert.match(command,/https:\/\/opendata\.aemet\.es\//);assert.doesNotMatch(command,/api_key|private-value|\/opendata\/api\//);
});
test('regression: observabilidad usa job audit del scrape existente',{tag:'regression'},async()=>{
 const w=fixture({fetcher:async()=>new Response(JSON.stringify({status:'success',data:{result:['backend','audit','external-data-service'].map(job=>({metric:{job},value:[1,'1']}))}})),compose:async()=> 'process_cpu_usage 0.1'});
 await w.observability();assert.equal(w.s.cases.observabilidad.status,'superado');
});
test('weather real exige fecha, distancia, hash y atribución',()=>{
 const c={reportedAt:'2027-01-01T10:00:00Z',weather:{observedAt:'2027-01-01T09:00:00Z',distanceMeters:1000,attribution:'AEMET',contentHash:'a'.repeat(64),metadataHash:'b'.repeat(64),temperatureCelsius:20,relativeHumidityPercent:null,precipitationMm:0}};
 assert.equal(weatherValid(c),true);
 for(const patch of [{observedAt:'2027-01-01T11:00:00Z'},{observedAt:'2026-12-31T23:00:00Z'},{distanceMeters:26000},{attribution:'unknown'},{metadataHash:'bad'}])assert.equal(weatherValid({...c,weather:{...c.weather,...patch}}),false);
});
test('el caso servicio caído recupera y comprueba una sola foto',async()=>{
 const calls=[],first={incidentId:1,nearbyAssets:[],districts:[],sources:[],weather:null,weatherCode:'NO_DATA'};let restored=false;
 const r={login:async()=> 'secret',mutate:async(args)=>{calls.push(args);if(args[0]==='start')restored=true;},sql:async()=> '1',request:async(path)=>({status:path.includes('/2/')&&!restored?404:200,data:path.includes('/2/')?{...first,incidentId:2}:first})};
 const w=fixture(r);w.s.incidents.first={id:1};w.s.firstContext=first;w.s.cases.fuentes_municipales={status:'superado'};
 const real=w.check.bind(w);w.check=async(name,fn)=>name==='servicio_recuperacion'?real(name,fn):true;
 w.create=async()=>{w.s.incidents.outage={id:2};return 2;};await w.business();
 assert.equal(w.s.cases.servicio_recuperacion.status,'superado');assert.equal(w.s.proofs.servicePending,true);assert.deepEqual(calls,[['stop','external-data-service'],['start','external-data-service']]);
});
test('foto previa alterada falla y recupera servicio en finally',async()=>{
 const calls=[],w=fixture({login:async()=> 'secret',mutate:async(args)=>calls.push(args),request:async()=>({status:200,data:{incidentId:1,changed:true}})});
 w.s.cases.fuentes_municipales={status:'superado'};w.s.incidents.first={id:1};w.s.firstContext={incidentId:1};
 const real=w.check.bind(w);w.check=async(name,fn)=>name==='servicio_recuperacion'?real(name,fn):true;
 await w.business();assert.equal(w.s.cases.servicio_recuperacion.status,'fallido');assert.equal(w.s.cases.servicio_recuperacion.reason,'OLD_PHOTO_CHANGED');assert.deepEqual(calls,[['stop','external-data-service'],['start','external-data-service']]);
});
test('regression: reanudar también comprueba la foto previa',{tag:'regression'},async()=>{
 const first={incidentId:1},w=fixture({login:async()=> 'secret',sql:async()=> '1',request:async(path)=>({status:200,data:path.includes('/2/')?{incidentId:2}:{incidentId:1,changed:true}})});
 w.s.cases.fuentes_municipales={status:'superado'};w.s.incidents={first:{id:1},outage:{id:2}};w.s.firstContext=first;w.s.proofs.servicePending=true;
 const real=w.check.bind(w);w.check=async(name,fn)=>name==='servicio_recuperacion'?real(name,fn):true;
 await w.business();assert.equal(w.s.cases.servicio_recuperacion.status,'fallido');
});
test('regression: caída de BD exige DOWN/UP, recupera y conserva recibos/foto',{tag:'regression'},async()=>{
 let down=false;const calls=[],first={incidentId:1};
 const w=fixture({login:async()=> 'secret',sql:async()=> '2|2',request:async()=>({status:200,data:first}),mutate:async args=>{calls.push(args);down=args[0]==='stop';},health:async(service,path='readiness')=>({status:down&&path==='readiness'?'DOWN':'UP'})});
 w.s.cases.fuentes_municipales={status:'superado'};w.s.incidents.first={id:1};w.s.firstContext=first;
 const real=w.check.bind(w);w.check=async(name,fn)=>name==='base_externa_recuperacion'?real(name,fn):true;
 await w.business();assert.equal(w.s.cases.base_externa_recuperacion.status,'superado');
 assert.deepEqual(calls,[['stop','external-data-db'],['start','external-data-db']]);
});
test('regression: no observar readiness DOWN sigue fallando y recupera la BD',{tag:'regression'},async()=>{
 const calls=[],w=fixture({login:async()=> 'secret',sql:async()=> '2|2',mutate:async args=>calls.push(args),health:async()=>({status:'UP'})});
 w.s.cases.fuentes_municipales={status:'superado'};
 const real=w.check.bind(w);w.check=async(name,fn)=>name==='base_externa_recuperacion'?real(name,fn):true;
 await w.business();assert.equal(w.s.cases.base_externa_recuperacion.status,'fallido');
 assert.equal(w.s.cases.base_externa_recuperacion.reason,'READINESS_LIVENESS_NOT_OBSERVED');
 assert.deepEqual(calls,[['stop','external-data-db'],['start','external-data-db']]);
});
test('archivo verificado rechaza sobrescritura y secretos',()=>{
 const dir=mkdtempSync(join(tmpdir(),'p5-archive-')),source=join(dir,'source'),w=fixture();
 writeFileSync(join(w.out,'safe.json'),'{}');assert.equal(seal(w.out,source),1);
 assert.throws(()=>seal(w.out,source),/EXISTS/);writeFileSync(join(w.out,'bad.json'),'AEMET_API_KEY=secret');assert.throws(()=>seal(w.out,join(dir,'bad')),/SECRET/);
});
test('un symlink no permite archivar configuración privada',()=>{if(process.platform==='win32')return;const w=fixture();symlinkSync('/etc/passwd',join(w.out,'linked.txt'));assert.throws(()=>seal(w.out,join(w.out,'..','archive')),/SYMLINK/);});
