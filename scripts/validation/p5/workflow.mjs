import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { createHash } from 'node:crypto';
import { atomic, fail, reconcile, scan } from './core.mjs';
import { poll } from './runtime.mjs';
const digest=x=>createHash('sha256').update(JSON.stringify(x)).digest('hex');
export function weatherValid(c){
 if(c.weather==null)return typeof c.weatherCode==='string'&&c.weatherCode.length>0;
 const w=c.weather,age=Date.parse(c.reportedAt)-Date.parse(w.observedAt);
 return Number.isFinite(age)&&age>=0&&age<=6*3600000&&Number.isFinite(w.distanceMeters)&&w.distanceMeters<=25000&&w.distanceMeters>=0
  &&typeof w.attribution==='string'&&w.attribution.includes('AEMET')&&/^[a-f0-9]{64}$/.test(w.contentHash??'')
  &&/^[a-f0-9]{64}$/.test(w.metadataHash??'')&&['temperatureCelsius','relativeHumidityPercent','precipitationMm'].every(k=>w[k]==null||Number.isFinite(w[k]));
}
export class Workflow {
 constructor(runtime,state,file,out,{timeout=180000}={}){this.r=runtime;this.s=state;this.file=file;this.out=out;this.timeout=timeout;mkdirSync(out,{recursive:true});}
 save(){atomic(this.file,this.s);}
 evidence(name,value){const text=JSON.stringify(value,null,2);scan(text);writeFileSync(join(this.out,name+'.json'),text,{flag:'wx',mode:0o600});}
 async check(name,fn,{force=false}={}){
  if(this.s.cases[name]?.status==='superado'&&!force)return true;
  let result;try{result=await fn();if(!result)result={status:'pendiente',reason:'PRECONDITION_OR_TIMEOUT'};}catch(e){result={status:'fallido',reason:/^[A-Z0-9_]+$/.test(e.message)?e.message:'COMMAND_OR_CONTRACT_FAILED'};}
  const previous=this.s.cases[name];this.s.cases[name]={...result,at:new Date().toISOString(),history:[...(previous?.history??[]),...(previous?[{status:previous.status,at:previous.at,reason:previous.reason}]:[])]};
  this.save();console.log(name+': '+result.status);if(this.r.signal?.aborted)fail('INTERRUPTED');return result.status==='superado';
 }
 async context(id,token){const r=await this.r.request('/incidents/'+id+'/urban-context',{token});if(r.status===404)return null;if(r.status!==200||r.data?.incidentId!==id)fail('CONTEXT_CONTRACT');return r.data;}
 async awaitContext(id,token){return poll(()=>this.context(id,token),{timeout:this.timeout});}
 async create(name){
  const citizen=await this.r.login('ciudadano');let record=this.s.incidents[name];
  if(record?.id)return record.id;
  if(record){
   let items=[],cursor=null;for(let page=0;page<20;page++){
    const r=await this.r.request('/incidents?reporter=me&pageSize=100'+(cursor?'&pageToken='+encodeURIComponent(cursor):''),{token:citizen});
    if(r.status!==200||!Array.isArray(r.data?.items))fail('RECONCILE_CONTRACT');items.push(...r.data.items);cursor=r.data.nextPageToken;if(!cursor)break;
   }
   record.id=reconcile(items,record.title);this.save();return record.id;
  }
  const categories=await this.r.request('/categories');if(categories.status!==200||!Array.isArray(categories.data)||!categories.data.length)fail('CATEGORIES_MISSING');
  record={title:'P5 validation '+this.s.id+' '+name,intentAt:new Date().toISOString()};this.s.incidents[name]=record;this.save();
  // El intent se guarda antes del POST. Si no llega la respuesta, resume solo reconcilia.
  const r=await this.r.request('/incidents',{method:'POST',token:citizen,body:{title:record.title,description:'Validacion funcional P5, no carga',categoryId:categories.data[0].id,latitude:36.7213,longitude:-4.4214,locationSource:'MAP'}});
  if(r.status!==201||!Number.isSafeInteger(r.data?.id)||r.data.id<=0)fail('CREATE_UNCERTAIN_REVIEW_REQUIRED');
  record.id=r.data.id;this.save();return record.id;
 }
 async stop(service){if(!this.s.stopped.includes(service)){this.s.stopped.push(service);this.save();}await this.r.mutate(['stop',service]);}
 async recover(){for(const service of [...this.s.stopped]){await this.r.mutate(['start',service],{recovery:true});this.s.stopped=this.s.stopped.filter(x=>x!==service);this.save();}}
 async health(){return this.check('salud',async()=>{
  for(const name of ['backend','audit-service','external-data-service']){
   if(!await poll(async()=>((await this.r.health(name))?.status==='UP'),{timeout:this.timeout}))fail('HEALTH_TIMEOUT');
  }
  return {status:'superado',scope:'tres procesos, proveedores aun no acreditados'};
 },{force:true});}
 async providers(enabled,aemet){
  if(!enabled)return;
  await this.check('fuentes_municipales',async()=>{
   const sources=await poll(async()=>{
    const text=await this.r.sql('external-data-db','select count(*) from catalog_sources where active_version_id is not null');return text==='3'?text:null;
   },{timeout:this.timeout});
   const text=await this.r.sql('external-data-db','select source,verified_at,active_version_id from catalog_sources order by source');this.evidence('catalogos-'+Date.now(),{aggregate:text});
   return sources?{status:'superado',scope:'tres catalogos persistidos; revisar fechas en evidencia'}:null;
  });
  if(aemet)await this.check('aemet_ingesta',async()=>{
   const text=await poll(async()=>{const s=await this.r.sql('external-data-db',"select count(*) from weather_observations where observed_at>now()-interval '6 hours' and observed_at<=now()");return Number(s)>0?s:null;},{timeout:this.timeout});
   this.evidence('weather-count-'+Date.now(),{recentObservations:text});return text?{status:'superado',scope:'observaciones recientes; elegibilidad por incidencia en caso weather'}:null;
  });
 }
 async observability(){
  await this.check('observabilidad',async()=>{
   const response=await this.r.fetcher('http://127.0.0.1:19090/api/v1/query?query='+encodeURIComponent('up'),{signal:AbortSignal.timeout(15000),redirect:'error'});
   const json=await response.json();if(json.status!=='success'||!Array.isArray(json.data?.result))fail('PROM_RESPONSE');
   for(const service of ['backend','audit-service','external-data-service']){
    const job=service==='audit-service'?'audit':service;
    const series=json.data.result.filter(x=>x.metric?.job===job);if(!series.length||series.some(x=>Number(x.value?.[1])!==1))fail('PROM_TARGET_NOT_UP');
    const metrics=await this.r.compose(['exec','-T',service,'curl','-fsS','--max-time','10','http://localhost:8081/actuator/prometheus']);
    this.evidence('metricas-'+service+'-'+Date.now(),{service,lines:metrics.split('\n').filter(l=>/^(external_data_|urbancontext_|process_cpu_usage|jvm_memory_used_bytes|hikaricp_connections)/.test(l))});
   }
   return {status:'superado',scope:'tres destinos UP y metricas saneadas; no es una medicion k6'};
  });
 }
 async districts(){
  const ok=await this.check('distritos_paginados',async()=>{
   let pageToken=null,version=null;const ids=new Set(),tokens=new Set();
   for(let page=0;page<100;page++){
    const url='http://localhost:8080/internal/v1/districts?pageSize=2'+(pageToken?'&pageToken='+encodeURIComponent(pageToken):'');
    const text=await this.r.compose(['exec','-T','external-data-service','sh','-c','exec curl -fsS --max-time 10 -H "X-Service-Key: $EXTERNAL_DATA_SERVICE_KEY" "$1"','--',url]);
    const p=JSON.parse(text);if(!Array.isArray(p.items)||!p.version||version&&version!==p.version)fail('DISTRICT_VERSION');version=p.version;
    for(const item of p.items){if(!item.externalId||!item.name||item.version!==version||ids.has(item.externalId))fail('DISTRICT_ITEM');ids.add(item.externalId);}
    pageToken=p.nextPageToken;if(!pageToken){
     if(!ids.size)fail('EMPTY_DISTRICTS');
     this.s.districtCatalog={version,entries:ids.size,pages:page+1};this.save();
     this.evidence('distritos-paginas-'+Date.now(),this.s.districtCatalog);
     return {status:'superado',scope:'paginas completas y coherentes; sincronizacion y panel se comprueban aparte'};
    }
    if(tokens.has(pageToken))fail('DISTRICT_CURSOR_LOOP');tokens.add(pageToken);
   }fail('DISTRICT_PAGE_LIMIT');
  },{force:!this.s.districtCatalog});
  if(!ok||!this.s.districtCatalog)return;
  await this.check('distritos_sincronizados',async()=>{
   const {version}=this.s.districtCatalog;let observed=null;
   const synced=await poll(async()=>{observed=await this.r.sql('postgres','select version from urban_district_catalog where singleton=true');return observed===version;},{timeout:this.timeout});
   this.evidence('distritos-sincronizacion-'+Date.now(),{expectedVersion:version,observedVersion:observed,synced:!!synced});
   return synced?{status:'superado',scope:'copia local de la misma version; panel visual pendiente'}:{status:'pendiente',reason:'WAITING_SCHEDULED_SYNC'};
  });
 }
 async verifySelection(id){
  if(!Number.isSafeInteger(id)||id<=0)fail('MODE_INVALID_ID');
  await this.check('seleccion_conservada',async()=>{
   const token=await this.r.login('operador'),before=await this.context(id,token);
   if(!before?.selectedAsset)return {status:'pendiente',reason:'NO_SELECTED_ASSET'};
   const hash=digest(before),previous=this.s.selectionVerification;
   if(previous&&(previous.incidentId!==id||previous.hash!==hash))fail('SELECTION_BASELINE_CHANGED');
   this.s.selectionVerification??={incidentId:id,hash,externalId:before.selectedAsset.externalId,source:before.selectedAsset.source};this.save();
   try{
    await this.stop('external-data-service');
    const during=await this.context(id,token);if(digest(during)!==hash)fail('SELECTED_PHOTO_CHANGED');
    await this.recover();if(!await poll(async()=>((await this.r.health('external-data-service'))?.status==='UP'),{timeout:this.timeout}))fail('RECOVERY_TIMEOUT');
    const after=await this.context(id,token);if(digest(after)!==hash)fail('SELECTED_PHOTO_CHANGED');
    if(await this.r.sql('postgres','select count(*) from urban_contexts where incident_id='+id)!=='1')fail('PHOTO_NOT_UNIQUE');
    this.evidence('seleccion-conservada-'+Date.now(),{incidentId:id,beforeHash:hash,duringHash:digest(during),afterHash:digest(after),selectedAsset:before.selectedAsset,photos:1});
    return {status:'superado',scope:'seleccion manual previa conservada antes/durante/despues de caida; sin nuevas altas ni cambios de seleccion por script'};
   }finally{await this.recover();}
  },{force:this.s.selectionVerification?.incidentId!==id});
 }
 async sourceDiagnostics({network=false}={}){
  const evidence={at:new Date().toISOString(),queries:{}};
  const queries={
   catalogs:`select coalesce(json_agg(t),'[]'::json) from (select s.source,s.verified_at,v.content_hash,(select count(*) from catalog_entries e where e.version_id=s.active_version_id) entries from catalog_sources s left join catalog_versions v on v.id=s.active_version_id order by s.source) t`,
   weather:`select row_to_json(t) from (select count(*) observations,max(observed_at) latest_observed_at,max(ingested_at) latest_ingested_at,count(*) filter(where observed_at>now()-interval '6 hours' and observed_at<=now()) recent_observations from weather_observations) t`,
   refresh:`select coalesce(json_agg(t),'[]'::json) from (select source,next_allowed_at,lease_until from refresh_states order by source) t`,
   calls:`select row_to_json(t) from (select count(*) calls_last_hour from provider_call_reservations where source='AEMET' and reserved_at>now()-interval '1 hour') t`,
   publicStop:`select row_to_json(t) from (select e.external_id,e.name,e.geometry->'coordinates'->>1 latitude,e.geometry->'coordinates'->>0 longitude from catalog_entries e join catalog_sources s on s.active_version_id=e.version_id where s.source='BUS_STOPS' and e.geometry->>'type'='Point' order by e.external_id limit 1) t`
  };
  for(const [name,query] of Object.entries(queries)){
   try{const text=await this.r.sql('external-data-db',query);evidence.queries[name]=text?JSON.parse(text):null;}
   catch{evidence.queries[name]={unavailable:true};}
  }
  try{
   const config=await this.r.config(),env=config.services['external-data-service'].environment;
   evidence.settings={urbanEnabled:env.EXTERNAL_DATA_URBAN_ENABLED,aemetEnabled:env.EXTERNAL_DATA_AEMET_ENABLED,aemetKeyPresent:!!env.AEMET_API_KEY,stations:env.EXTERNAL_DATA_AEMET_STATIONS,interval:env.EXTERNAL_DATA_AEMET_REFRESH_INTERVAL,maximumCalls:env.EXTERNAL_DATA_AEMET_MAX_CALLS_PER_HOUR};
  }catch{evidence.settings={unavailable:true};}
  try{
   const text=await this.r.compose(['exec','-T','external-data-service','curl','-fsS','--max-time','10','http://localhost:8081/actuator/prometheus']);
   evidence.metrics=text.split('\n').filter(l=>/^(external_data_|urbancontext_)/.test(l));
  }catch{evidence.metricsUnavailable=true;}
  if(network){
   // HEAD de la raíz pública: sin api_key, sin operación autenticada ni URLs de descarga.
   // No adelanta ciclos ni modifica reservas, cuota, red, TLS o timeouts del cliente Java.
   try{
    const text=await this.r.compose(['exec','-T','external-data-service','sh','-c','curl -sS -I --connect-timeout 2 --max-time 5 --output /dev/null --write-out "%{http_code}|%{time_namelookup}|%{time_connect}|%{time_appconnect}|%{time_total}|%{ssl_verify_result}" https://opendata.aemet.es/ 2>/dev/null; probe_exit=$?; printf "\\n%s\\n" "$probe_exit"']);
    const [times,exit]=text.trim().split('\n'),v=times.split('|').map(Number);
    if(v.length!==6||!v.every(Number.isFinite)||!/^\d+$/.test(exit))fail('NETWORK_PROBE_RESPONSE');
    evidence.publicNetwork={scope:'HEAD public root without authentication; not API/JDK validation',httpStatus:v[0],dnsSeconds:v[1],connectSeconds:v[2],tlsSeconds:v[3],totalSeconds:v[4],tlsVerifyResult:v[5],exitCode:Number(exit)};
   }catch{evidence.publicNetwork={unavailable:true};}
  }
  this.evidence('diagnostico-fuentes-'+Date.now(),evidence);
 }
 async business(){
  if(this.s.cases.fuentes_municipales?.status!=='superado')return;
  const token=await this.r.login('operador');
  const ok=await this.check('alta_contexto',async()=>{
   const id=await this.create('first'),c=await this.awaitContext(id,token);if(!c)return null;
   if(!Array.isArray(c.districts)||!Array.isArray(c.sources)||!Array.isArray(c.nearbyAssets))fail('CONTEXT_CONTRACT');
   this.evidence('contexto-'+Date.now(),c);this.s.firstContext=c;this.save();return {status:'superado'};
  });if(!ok)return;
  await this.districts();
  await this.check('seleccion_conservada',async()=>{
   const id=this.s.incidents.first.id;let c=await this.context(id,token);if(!c.nearbyAssets?.length)return {status:'pendiente',reason:'NO_REAL_CANDIDATE'};
   const a=c.nearbyAssets[0];
   if(!c.selectedAsset){
    if(this.s.selectionIntent)fail('SELECTION_UNCERTAIN_REVIEW_REQUIRED');
    this.s.selectionIntent={externalId:a.externalId,source:a.source};this.save();
    const r=await this.r.request('/incidents/'+id+'/urban-context:select-asset',{method:'POST',token,body:this.s.selectionIntent});if(r.status!==200)fail('SELECTION_UNCERTAIN_REVIEW_REQUIRED');c=await this.context(id,token);
   }
   if(c.selectedAsset?.externalId!==a.externalId||c.selectedAsset?.source!==a.source)fail('SELECTION_CHANGED');
   this.s.firstContext=c;this.save();this.evidence('seleccion-'+Date.now(),c);return {status:'superado',scope:'seleccion por API; conservacion contrastada en casos de caida'};
  });
  await this.check('weather_visible_api',async()=>weatherValid(this.s.firstContext)?{status:'superado',scope:this.s.firstContext.weather?'weather con unidades/fecha/atribucion':'ausencia explicita; no acredita weather poblado'}:{status:'fallido',reason:'WEATHER_CONTRACT'});
  await this.check('servicio_recuperacion',async()=>{
   if(this.s.incidents.outage?.id){const c=await this.context(this.s.incidents.outage.id,token);if(c){
    if(!this.s.proofs.servicePending)fail('RECOVERY_UNCERTAIN_REVIEW_REQUIRED');
    if(digest(await this.context(this.s.incidents.first.id,token))!==digest(this.s.firstContext))fail('OLD_PHOTO_CHANGED');
    if(await this.r.sql('postgres','select count(*) from urban_contexts where incident_id='+this.s.incidents.outage.id)!=='1')fail('PHOTO_NOT_UNIQUE');
    return {status:'superado',scope:'recuperacion reconciliada con pendiente previamente acreditado'};
   }}
   try{
    await this.stop('external-data-service');
    const old=await this.context(this.s.incidents.first.id,token);if(digest(old)!==digest(this.s.firstContext))fail('OLD_PHOTO_CHANGED');
    const id=await this.create('outage');
    if(await this.context(id,token))fail('EXPECTED_CONTEXT_PENDING');
    const pending=await this.r.sql('postgres',"select count(*) from event_publication where completion_date is null and event_type like '%ContextResolutionRequested%'");
    if(Number(pending)<1)fail('EXPECTED_OUTBOX_PENDING');
    this.s.proofs.servicePending=true;this.save();
    await this.recover();const c=await this.awaitContext(id,token);if(!c)return null;
    const count=await this.r.sql('postgres','select count(*) from urban_contexts where incident_id='+id);if(count!=='1')fail('PHOTO_NOT_UNIQUE');
    this.s.outageContext=c;this.save();this.evidence('recuperacion-'+Date.now(),{context:c,previousContext:old,previousHash:digest(old),photos:Number(count)});
    return {status:'superado',scope:'alta201 con servicio caido, foto previa intacta y recuperacion unica'};
   }finally{await this.recover();}
  });
  await this.check('base_externa_recuperacion',async()=>{
   const before=await this.r.sql('external-data-db','select count(*),count(distinct event_id) from resolution_receipts');
   try{
    await this.stop('external-data-db');
    const down=await poll(async()=>{const ready=await this.r.health('external-data-service'),live=await this.r.health('external-data-service','liveness');return ready?.status==='DOWN'&&live?.status==='UP'?{ready,live}:null;},{timeout:this.timeout});
    if(!down)fail('READINESS_LIVENESS_NOT_OBSERVED');
    await this.recover();if(!await poll(async()=>((await this.r.health('external-data-service'))?.status==='UP'),{timeout:this.timeout}))fail('RECOVERY_TIMEOUT');
    const after=await this.r.sql('external-data-db','select count(*),count(distinct event_id) from resolution_receipts');if(before!==after)fail('RECEIPTS_CHANGED');
    const c=await this.context(this.s.incidents.first.id,token);if(digest(c)!==digest(this.s.firstContext))fail('OLD_PHOTO_CHANGED');
    this.evidence('bd-recuperacion-'+Date.now(),{before,after,...down});return {status:'superado'};
   }finally{await this.recover();}
  });
  await this.check('reinicio_backend_pendiente',async()=>{
   if(this.s.incidents.restart?.id){const old=await this.context(this.s.incidents.restart.id,token);if(old)return {status:'pendiente',reason:'RESTART_WINDOW_UNCERTAIN_REVIEW_REQUIRED'};}
   try{
    await this.stop('external-data-service');const id=await this.create('restart');
    if(await this.context(id,token))fail('EXPECTED_CONTEXT_PENDING');
    const pending=await this.r.sql('postgres',"select count(*) from event_publication where completion_date is null and event_type like '%ContextResolutionRequested%'");if(Number(pending)<1)fail('EXPECTED_OUTBOX_PENDING');
    await this.recover();
    const justBefore=await this.r.sql('postgres',"select count(*) from event_publication where completion_date is null and event_type like '%ContextResolutionRequested%'");
    await this.r.mutate(['restart','backend']);
    if(!await poll(async()=>((await this.r.health('backend'))?.status==='UP'),{timeout:this.timeout}))fail('BACKEND_TIMEOUT');
    const fresh=await this.r.login('operador');const c=await this.awaitContext(id,fresh);if(!c)return null;
    if(await this.r.sql('postgres','select count(*) from urban_contexts where incident_id='+id)!=='1')fail('PHOTO_NOT_UNIQUE');
    const drained=await poll(async()=>(await this.r.sql('postgres',"select count(*) from event_publication where completion_date is null and event_type like '%ContextResolutionRequested%'"))==='0',{timeout:this.timeout});
    if(!drained)return null;
    return Number(justBefore)>0?{status:'superado',scope:'pendiente antes del reinicio, foto unica y drenaje posterior'}:{status:'pendiente',reason:'DELIVERED_BEFORE_RESTART_WINDOW'};
   }finally{await this.recover();}
  });
 }
}
