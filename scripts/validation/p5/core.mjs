import { existsSync, writeFileSync, renameSync, mkdirSync, openSync, readSync, closeSync } from 'node:fs';
import { dirname, resolve, relative, isAbsolute, sep } from 'node:path';
import { randomBytes, randomUUID, createHash } from 'node:crypto';
import { generateJwtKeys } from '../../jwt-keys.mjs';
export const APP_SHA='960f96cc2a275d55594d46bbb4273867a56d8da9';
export const PROJECT='urbanpulse-p5-final';
export function fail(code){throw new Error(code);}
export function validationMode(values){
 const diagnostics=!!values['diagnostics-only'],selection=values['check-selection'];
 if(diagnostics&&selection!==undefined||(diagnostics||selection!==undefined)&&(values['without-providers']||values['without-aemet']))fail('MODE_CONFLICT');
 if(selection!==undefined){const id=Number(selection);if(!/^[1-9]\d*$/.test(selection)||!Number.isSafeInteger(id))fail('MODE_INVALID_ID');return {kind:'selection',incidentId:id};}
 return {kind:diagnostics?'diagnostics':'full'};
}
export function assertPaths(target,destination,tools){
 const inside=(root,p)=>{const r=relative(root,p);return r===''||r!=='..'&&!r.startsWith('..'+sep)&&!isAbsolute(r);};
 const t=resolve(target),d=resolve(destination),s=resolve(tools);
 if(inside(s,t)||inside(t,d)||dirname(d)===d||[t,d].some(p=>/(^|[\\/])(urbanpulse-exp2[^\\/]*|frozen-v020)([\\/]|$)/i.test(p)))fail('PATH_ISOLATION');
}
export function cleanEnv(input=process.env){
 const env={...input};for(const key of Object.keys(env))if(/^(URBANPULSE_|EXTERNAL_DATA_|JWT_|AEMET_|DB_|AUDIT_|GRAFANA_|BACKEND_|SPRING_|COMPOSE_)/.test(key)||['BASH_ENV','ENV'].includes(key))delete env[key];
 return {...env,MSYS_NO_PATHCONV:'1',COMPOSE_PARALLEL_LIMIT:'1'};
}
export function privateConfig(file,base){
 if(existsSync(file))fail('PRIVATE_CONFIG_EXISTS');
 const values={...generateJwtKeys(),DB_NAME:'urbanpulse',EXTERNAL_DATA_URBAN_ENABLED:'false',EXTERNAL_DATA_AEMET_ENABLED:'false',AEMET_API_KEY:''};
 for(const key of ['DB_PASSWORD','AUDIT_DB_PASSWORD','EXTERNAL_DATA_DB_PASSWORD','AUDIT_SERVICE_KEY','EXTERNAL_DATA_SERVICE_KEY','GRAFANA_ADMIN_PASSWORD'])values[key]=randomBytes(32).toString('hex');
 mkdirSync(dirname(file),{recursive:true});writeFileSync(file,base.split(/\r?\n/).filter(l=>!Object.hasOwn(values,l.split('=')[0])).join('\n')+'\n'+Object.entries(values).map(([k,v])=>`${k}=${v}`).join('\n')+'\n',{flag:'wx',mode:0o600});
}
export function atomic(file,data){mkdirSync(dirname(file),{recursive:true});const tmp=file+'.'+randomUUID()+'.tmp';writeFileSync(tmp,JSON.stringify(data,null,2)+'\n',{flag:'wx',mode:0o600});renameSync(tmp,file);}
export function scan(text){if(/eyJ[\w-]{5,}\.[\w-]{5,}\.[\w-]{5,}|(?:JWT_SECRET|JWT_PRIVATE_KEY|AEMET_API_KEY|AUDIT_SERVICE_KEY|EXTERNAL_DATA_SERVICE_KEY)["']?\s*[=:]|-----BEGIN .*PRIVATE KEY-----|[?&](?:api_key|token|signature)=/i.test(text))fail('SECRET_EVIDENCE');}
export function assertConfig(config){
 if(config.services?.k6)fail('ISOLATION_K6');
 for(const s of Object.values(config.services??{})){
  if(!s.container_name?.startsWith(PROJECT+'-'))fail('ISOLATION_NAME');
  for(const p of s.ports??[])if(p.host_ip!=='127.0.0.1'||Number(p.published)<13000)fail('ISOLATION_PORT');
  for(const v of s.volumes??[])if(v.type==='volume'&&(!config.volumes?.[v.source]?.name?.startsWith(PROJECT+'_')||config.volumes[v.source].external))fail('ISOLATION_VOLUME');
 }
 const e=config.services?.backend?.environment;
 if(e?.URBANPULSE_CONTEXT_MODE!=='remote'||e.DB_URL!=='jdbc:postgresql://postgres:5432/urbanpulse'||e.SPRING_PROFILES_ACTIVE!=='dev')fail('ISOLATION_MODE');
 if(config.services?.['external-data-service']?.environment?.EXTERNAL_DATA_SERVICE_KEY!==e.EXTERNAL_DATA_SERVICE_KEY||!e.EXTERNAL_DATA_SERVICE_KEY)fail('ISOLATION_KEY');
}
export function reconcile(items,title){const found=items.filter(x=>x.title===title);if(found.length!==1||!Number.isSafeInteger(found[0].id)||found[0].id<=0)fail('POST_AMBIGUOUS_REVIEW_REQUIRED');return found[0].id;}
export function hash(file){const h=createHash('sha256'),b=Buffer.alloc(1024*1024),fd=openSync(file,'r');try{let n;while((n=readSync(fd,b,0,b.length,null)))h.update(b.subarray(0,n));}finally{closeSync(fd);}return h.digest('hex');}
