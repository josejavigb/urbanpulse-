import { spawn } from 'node:child_process';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { APP_SHA, PROJECT, cleanEnv, assertConfig, fail } from './core.mjs';
export const sleep=ms=>new Promise(r=>setTimeout(r,ms));
export async function poll(probe,{timeout=180000,interval=5000,now=Date.now,wait=sleep}={}){
 const end=now()+timeout;do{const value=await probe();if(value)return value;if(now()>=end)return null;await wait(interval);}while(true);
}
export class Runtime {
 constructor(root,{command,fetcher=fetch,signal}={}){this.root=resolve(root);this.envFile=join(this.root,'data/p5-final/.env');this.inject=command;this.fetcher=fetcher;this.signal=signal;this.healthObservations=[];}
 async command(bin,args,{cwd=this.root,timeout=60000,interactive=false,recovery=false}={}){
  if(this.inject)return this.inject(bin,args,{cwd,timeout,interactive});
  return new Promise((ok,no)=>{
   let text='',size=0;const child=spawn(bin,args,{cwd,env:cleanEnv(),windowsHide:!interactive,
    stdio:interactive?'inherit':['ignore','pipe','pipe'],signal:recovery?undefined:this.signal});
   const timer=setTimeout(()=>{child.kill();no(new Error('COMMAND_TIMEOUT'));},timeout);
   if(!interactive){child.stdout.on('data',d=>{size+=d.length;if(size>16*1024**2){child.kill();no(new Error('COMMAND_SIZE'));}else text+=d;});child.stderr.on('data',()=>{});}
   child.on('error',()=>{clearTimeout(timer);no(new Error('COMMAND_START_OR_INTERRUPTED'));});
   child.on('close',code=>{clearTimeout(timer);code===0?ok(text.trim()):no(new Error('COMMAND_EXIT_'+code));});
  });
 }
 async compose(args,options){return this.command('docker',['compose','-p',PROJECT,'--env-file',this.envFile,'--profile','app','--profile','observability','-f','docker-compose.yml','-f','services/external-data/compose.integrated-validation.yml',...args],options);}
 async config(options){const c=JSON.parse(await this.compose(['config','--format','json'],options));assertConfig(c);return c;}
 async ownership({fresh=false,recovery=false}={}){
  const options={recovery};
  if((await this.command('git',['rev-parse','HEAD'],options))!==APP_SHA||await this.command('git',['status','--porcelain'],options))fail('WORKTREE_DRIFT');
  const c=await this.config(options);
  const ids=(await this.command('docker',['ps','-aq','--filter','label=com.docker.compose.project='+PROJECT],options)).split(/\s+/).filter(Boolean);
  const vols=(await this.command('docker',['volume','ls','-q','--filter','label=com.docker.compose.project='+PROJECT],options)).split(/\s+/).filter(Boolean);
  if(fresh&&(ids.length||vols.length))fail('EXISTING_STACK_WITHOUT_STATE');
  if(ids.length){const inspected=JSON.parse(await this.command('docker',['inspect',...ids],options));for(const x of inspected){
   const labels=x.Config?.Labels??{};
   const working=labels['com.docker.compose.project.working_dir']?.replaceAll('\\','/').toLowerCase();
   if(labels['com.docker.compose.project']!==PROJECT||working!==this.root.replaceAll('\\','/').toLowerCase())fail('CONTAINER_NOT_OWNED');
   if(!Object.values(c.services).some(s=>s.container_name===x.Name?.replace(/^\//,'')))fail('CONTAINER_UNEXPECTED');
  }}return c;
 }
 async mutate(args,options){await this.ownership({recovery:options?.recovery});return this.compose(args,options);}
 async health(service,path='readiness'){
  if(this.signal?.aborted)fail('INTERRUPTED');
  // Readiness puede esperar los 30 s de adquisición JDBC por defecto. Un corte
  // a 10 s oculta el 503 y confunde el error del probe con el estado del servicio.
  const seconds=path==='readiness'?45:10;
  const observation={service,path,at:new Date().toISOString(),timeoutSeconds:seconds};
  try{
   const text=await this.compose(['exec','-T',service,'curl','-sS','--max-time',String(seconds),'-w','\n%{http_code}','http://localhost:8081/actuator/health/'+path]);
   const split=text.lastIndexOf('\n');
   if(split<0||!/^\d{3}$/.test(text.slice(split+1)))fail('HEALTH_RESPONSE');
   observation.httpStatus=Number(text.slice(split+1));
   const value=JSON.parse(text.slice(0,split));
   if(!['UP','DOWN','UNKNOWN','OUT_OF_SERVICE'].includes(value?.status))fail('HEALTH_RESPONSE');
   observation.status=value.status;return value;
  }catch(e){observation.reason=/^(COMMAND_[A-Z0-9_]+|HEALTH_RESPONSE)$/.test(e.message)?e.message:'HEALTH_PROBE_FAILED';return null;}
  finally{this.healthObservations.push(observation);if(this.healthObservations.length>80)this.healthObservations.shift();}
 }
 async sql(service,query){return this.compose(['exec','-T',service,'sh','-c','exec psql -X -v ON_ERROR_STOP=1 -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"','--',query]);}
 async request(path,{method='GET',token,body}={}){
  const headers={'Content-Type':'application/json'};if(token)headers.Authorization='Bearer '+token;
  const response=await this.fetcher('http://127.0.0.1:18080/api/v1'+path,{method,headers,body:body===undefined?undefined:JSON.stringify(body),redirect:'error',signal:AbortSignal.any([AbortSignal.timeout(15000),...(this.signal?[this.signal]:[])])});
  const text=await response.text();if(text.length>1024*1024)fail('API_TOO_LARGE');
  let data;try{data=text?JSON.parse(text):null;}catch{fail('API_NOT_JSON');}return {status:response.status,data};
 }
 async login(role){const r=await this.request('/auth/login',{method:'POST',body:{email:role+'@urbanpulse.dev',password:'urbanpulse-dev'}});if(r.status!==200||!r.data?.accessToken)fail('AUTH_FAILED');return r.data.accessToken;}
}
