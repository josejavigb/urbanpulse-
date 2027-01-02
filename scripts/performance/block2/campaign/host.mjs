import { spawn } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync, appendFileSync, copyFileSync, readdirSync, realpathSync, statfsSync } from 'node:fs';
import { join, resolve, sep } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { hostname } from 'node:os';
import { POLICY, MATRIX, assertIdentity, fingerprint, fail } from './policy.mjs';
import { hashFile, files } from './archive.mjs';
import { Guard } from './monitor.mjs';
export { ownedEvent } from './monitor.mjs';
export const TOOL_ROOT=fileURLToPath(new URL('../../../../',import.meta.url));
const INPUT='scripts/performance/exp2-capacity';
export function bytes(value){
  const m=/^([\d.]+)\s*(B|KiB|MiB|GiB|TiB|kB|MB|GB)$/.exec(value.trim());
  if(!m)fail('MEMORY_UNIT');
  return Number(m[1])*({B:1,KiB:1024,MiB:1024**2,GiB:1024**3,TiB:1024**4,kB:1000,MB:1e6,GB:1e9}[m[2]]);
}
export function parseWsl(text){
  const read=name=>{const m=new RegExp('^'+name+':?\\s+(\\d+)','m').exec(text.replaceAll('\r',''));if(!m)fail('WSL_EVIDENCE');return Number(m[1]);};
  return {total:read('MemTotal')*1024,available:read('MemAvailable')*1024,swapUsed:(read('SwapTotal')-read('SwapFree'))*1024,
    swapInPages:read('pswpin'),swapOutPages:read('pswpout')};
}
export function parseStats(s){
  const [used,limit]=s.MemUsage.split('/');const cpu=Number(s.CPUPerc.replace('%',''));
  if(!Number.isFinite(cpu))fail('DOCKER_STATS');
  return {id:s.ID,cpu,memory:bytes(used),limit:bytes(limit),pids:Number(s.PIDs)};
}
export class Runtime {
  constructor(options){
    this.options=options;this.root=resolve(options.worktree);this.baseline=resolve(options.baseline);this.destination=resolve(options.archive);
    this.env={...process.env,MSYS_NO_PATHCONV:'1',COMPOSE_PROJECT_NAME:POLICY.project,COMPOSE_PATH_SEPARATOR:'|',
      COMPOSE_FILE:`docker-compose.yml|${INPUT}/resources.compose.yml|${INPUT}/photos.compose.yml`,
      EXP2_BACKEND_CPUS:'2',EXP2_BACKEND_MEMORY:String(POLICY.appMemory),EXP2_POSTGRES_CPUS:'2',EXP2_POSTGRES_MEMORY:String(POLICY.appMemory),
      EXP2_K6_CPUS:'2',EXP2_K6_MEMORY:String(POLICY.k6Memory),ACCOUNTS:'volume',SIZE:'10000',URBANPULSE_CONTEXT_IMPORT_ENABLED:'false',
      VOLUME_WORK_DB:'urbanpulse_bench',VOLUME_DB_SERVICE:'postgres',BACKEND_DB_NAME:'urbanpulse_bench',SPRING_PROFILES_ACTIVE:'dev,perf',SPRING_APPLICATION_JSON:''};
    delete this.env.BASH_ENV;delete this.env.ENV;
    this.bash=process.env.EXP2_GIT_BASH;
    this.prometheus=process.env.PROMETHEUS_URL||'http://127.0.0.1:9090';
    const url=new URL(this.prometheus);if(!['http:','https:'].includes(url.protocol)||url.username||url.password||url.search||url.hash)fail('PROM_URL');
    if(!['127.0.0.1','localhost','[::1]'].includes(url.hostname))fail('PROM_NOT_LOCAL');
  }
  async exec(command,args,{cwd=this.root,timeout=30000,log=null,runner=false}={}){
    return new Promise((resolvePromise,reject)=>{
      const child=spawn(command,args,{cwd,env:this.env,windowsHide:true,stdio:['ignore','pipe','pipe']});
      if(runner)this.runner=child;
      let output='',size=0,settled=false;
      const timer=timeout?setTimeout(()=>{child.kill();finish(new Error('COMMAND_TIMEOUT'));},timeout):null;
      const finish=(error,result)=>{if(settled)return;settled=true;if(timer)clearTimeout(timer);error?reject(error):resolvePromise(result);};
      for(const stream of [child.stdout,child.stderr])stream.on('data',data=>{
        if(settled)return;
        try{if(log)appendFileSync(log,data);else {size+=data.length;if(size>16*1024**2){child.kill();finish(new Error('COMMAND_OUTPUT_LIMIT'));return;}if(stream===child.stdout)output+=data.toString();}}
        catch{finish(new Error('LOG_IO'));}
      });
      child.on('error',()=>finish(new Error('COMMAND_START')));
      child.on('close',code=>{if(runner&&this.runner===child)this.runner=null;finish(null,{code,text:output});});
    });
  }
  async read(command,args,options){const r=await this.exec(command,args,options);if(r.code!==0)fail('COMMAND_FAILED');return r.text.trim();}
  async json(command,args,options){try{return JSON.parse(await this.read(command,args,options));}catch{fail('COMMAND_JSON');}}
  node(args,options){return this.read(process.execPath,args,options);}
  compose(args,options){return this.read('docker',['compose',...args],options);}
  inspect(ids){return this.json('docker',['inspect',...ids]);}
  async configuredServices(){
    const compose=JSON.parse(await this.compose(['--profile','app','--profile','loadtest','--profile','observability','config','--format','json']));
    const quotas={backend:[2,POLICY.appMemory],postgres:[2,POLICY.appMemory],k6:[2,POLICY.k6Memory],prometheus:[.5,512*1024**2],grafana:[.5,384*1024**2],'postgres-exporter':[.25,128*1024**2],mailpit:[.25,128*1024**2]};
    for(const [name,[cpus,memory]]of Object.entries(quotas)){
      const s=compose.services[name];if(!s||Number(s.cpus)!==cpus||Number(s.mem_limit)!==memory)fail('COMPOSE_QUOTAS');
    }
    this.quotas=quotas;
    return compose;
  }
  async host(){
    const ps='$o=Get-CimInstance Win32_OperatingSystem; $p=Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory; [pscustomobject]@{available=[double]$o.FreePhysicalMemory*1024;total=[double]$o.TotalVisibleMemorySize*1024;pagesInput=[double]$p.PagesInputPersec}|ConvertTo-Json -Compress';
    const [windows,wsl]=await Promise.all([
      this.json('powershell.exe',['-NoProfile','-NonInteractive','-Command',ps],{timeout:10000}),
      this.read('wsl.exe',['-e','sh','-c','cat /proc/meminfo; cat /proc/vmstat'],{timeout:10000}).then(parseWsl),
    ]);return {windows,wsl};
  }
  async space(){
    for(const [path,min]of [[this.root,10*1024**3],[this.destination,20*1024**3]]){
      const s=statfsSync(path);if(Number(s.bavail)*Number(s.bsize)<min)fail('DISK_SPACE');
    }
  }
  async preflight(){
    if(process.platform!=='win32')fail('WINDOWS_REQUIRED');
    if(!/^[Ee]:[\\/]/.test(this.destination)||!existsSync(this.destination))fail('ARCHIVE_E_DIRECTORY_REQUIRED');
    for(const path of [TOOL_ROOT,this.destination,this.baseline])if(realpathSync(path).toLowerCase().startsWith(realpathSync(this.root).toLowerCase()+sep))fail('ISOLATION');
    if(realpathSync(TOOL_ROOT)===realpathSync(this.root)||realpathSync(this.baseline)===realpathSync(this.root))fail('ISOLATION');
    if(await this.read('git',['status','--porcelain'],{cwd:TOOL_ROOT}))fail('TOOLS_DIRTY');
    const sha=await this.read('git',['rev-parse','HEAD']);
    const version=await import(pathToFileURL(join(this.root,'scripts/performance/kit/version.mjs')));
    assertIdentity({sha,kit:version.KIT_VERSION,dirty:!!await this.read('git',['status','--porcelain'])});
    if(await this.read('git',['rev-parse','v0.2.1^{commit}'])!==POLICY.sha
        ||await this.read('git',['rev-parse','HEAD'],{cwd:this.baseline})!==POLICY.baseline
        ||await this.read('git',['status','--porcelain'],{cwd:this.baseline}))fail('REFERENCE_IDENTITY');
    if(!this.bash||!existsSync(this.bash)||!/[\\/]bash\.exe$/i.test(this.bash))fail('GIT_BASH_PATH');
    await this.read(this.bash,['--noprofile','--norc','-c','test "${BASH_VERSINFO[0]}" -ge 4']);
    const info=await this.json('docker',['info','--format','{{json .}}']);
    if(info.NCPU!==8||info.MemTotal<9*1024**3||info.MemTotal>11*1024**3)fail('DOCKER_RESOURCES');
    if(await this.read('docker',['ps','-aq','--filter',`label=com.docker.compose.project=${POLICY.project}`,'--filter','label=com.docker.compose.service=k6']))fail('OTHER_K6');
    for(const file of ['resources.compose.yml','photos.compose.yml']){
      if(hashFile(join(this.root,INPUT,file))!==hashFile(join(this.baseline,INPUT,file)))fail('OVERLAY_CHANGED');
    }
    for(const [name,hash]of [['pool-43750.json',POLICY.pool],['samples-10000.json',POLICY.smallPool]])
      if(hashFile(join(this.root,INPUT,name))!==hash)fail('POOL_HASH');
    const [backend]=await this.inspect(['urbanpulse-backend']);
    if(backend.Config.Labels?.['com.docker.compose.project']!==POLICY.project)fail('DOCKER_PROJECT');
    const secret=backend.Config.Env.find(s=>s.startsWith('JWT_SECRET='));if(!secret||!secret.slice(11))fail('JWT_MISSING');
    this.env.JWT_SECRET=secret.slice(11);
    if(backend.Config.Env.some(s=>s==='URBANPULSE_STORAGE_ACTIVE_LOCATION=OBJECT'))fail('FROZEN_STORAGE');
    const [volume]=await this.json('docker',['volume','inspect',POLICY.photoVolume]);
    if(volume.Labels?.['urbanpulse.purpose']!=='exp2-v020'||!backend.Mounts.some(m=>m.Destination==='/data/attachments'&&m.Name===POLICY.photoVolume))fail('PHOTOGRAPHS');
    await this.node(['scripts/performance/block2/reference.mjs','git','v0.2.1']);
    await this.node(['scripts/performance/block2/reference.mjs','compose-live',this.baseline,this.root]);
    const compose=await this.configuredServices();
    const quotas=this.quotas;
    const actualEnv=Object.fromEntries(backend.Config.Env.map(v=>{const i=v.indexOf('=');return [v.slice(0,i),v.slice(i+1)];}));
    for(const [key,value]of Object.entries(compose.services.backend.environment))
      if(value!==null&&actualEnv[key]!==String(value))fail('LIVE_BACKEND_ENV');
    await this.space();await this.verifyReference();
    const host=await this.host();new Guard().observe({at:Date.now(),windowsAvailable:host.windows.available,wslAvailable:host.wsl.available,containers:[]});
    if(host.windows.available<POLICY.availableMinimum||host.wsl.available<POLICY.availableMinimum)fail('MEMORY_PREFLIGHT');
    this.lastHost={at:Date.now(),...host};
    const live=await this.sample();
    for(const name of Object.keys(quotas).filter(n=>n!=='k6'))if(!live.containers.some(c=>c.service===name))fail('SERVICE_MISSING_PREFLIGHT');
    const ready=await fetch(new URL('/-/ready',this.prometheus),{signal:AbortSignal.timeout(10000)});if(!ready.ok)fail('PROM_READY');
    const { QUERIES,REQUIRED,prometheus,assessCoverage }=await import('./evidence.mjs');const now=Date.now()/1000;
    for(const name of REQUIRED){
      const body=await prometheus(this.prometheus,QUERIES[name],now-45,now);assessCoverage(body,now-30,now,true);
      if(name==='hikariMax'&&body.data.result.some(s=>s.values.some(v=>Number(v[1])!==10)))fail('HIKARI_CHANGED');
      if(name==='up'&&body.data.result.some(s=>Number(s.values.at(-1)?.[1])!==1))fail('PROM_NOT_UP');
    }
    const baselineMetas=files(join(this.baseline,'scripts/performance/results')).filter(f=>f.endsWith(sep+'meta.json'));
    this.baselineMeta=baselineMetas.map(file=>({file,meta:JSON.parse(readFileSync(file,'utf8'))}))
      .find(v=>v.meta.git?.sha===POLICY.baseline&&v.meta.dataset?.fingerprint===POLICY.dataset);
    if(!this.baselineMeta)fail('BASELINE_META_MISSING');
    const profiles=Object.fromEntries(MATRIX.map(b=>[b.name,hashFile(this.profile(b))]));
    const tools=Object.fromEntries(files(fileURLToPath(new URL('.',import.meta.url))).filter(f=>f.endsWith('.mjs')).map(f=>[f.split(/[\\/]/).at(-1),hashFile(f)]));
    return {policy:POLICY,baseline:this.baseline,worktree:this.root,archive:this.destination,profiles,tools,
      toolCommit:await this.read('git',['rev-parse','HEAD'],{cwd:TOOL_ROOT}),machine:fingerprint(hostname()),prometheus:this.prometheus,
      runtime:{node:process.version,dockerCpus:info.NCPU,dockerMemoryBytes:info.MemTotal,windowsMemoryBytes:host.windows.total,wslMemoryBytes:host.wsl.total},
      overlays:Object.fromEntries(['resources.compose.yml','photos.compose.yml'].map(f=>[f,hashFile(join(this.root,INPUT,f))])),
      baselineMetaHash:hashFile(this.baselineMeta.file),
      configuration:fingerprint({backend:compose.services.backend,postgres:compose.services.postgres,k6:compose.services.k6,quotas})};
  }
  profile(b){return join(this.root,'docs/specs/search/009-capacidad-picos/campaign-v021/profiles',b.name+'.json');}
  async verifyReference(){
    await this.node(['scripts/volume-data/volume.mjs','verify','urbanpulse_ref_10000']);
    const value=await this.sql('select fingerprint from dataset_info','urbanpulse_ref_10000');if(value!==POLICY.dataset)fail('DATASET_FINGERPRINT');
  }
  sql(query,db='urbanpulse_bench'){return this.compose(['exec','-T','postgres','sh','-c','exec psql -U "$POSTGRES_USER" -d "$1" -At -v ON_ERROR_STOP=1 -c "$2"','--',db,query]);}
  async sample(){
    const now=Date.now();
    if(!this.lastHost||now-this.lastHost.at>=POLICY.hostPollMs)this.lastHost={at:now,...await this.host()};
    const ids=(await this.read('docker',['ps','-q','--no-trunc','--filter',`label=com.docker.compose.project=${POLICY.project}`],{timeout:10000})).split(/\s+/).filter(Boolean);
    if(!ids.length)fail('NO_CONTAINERS');
    const stats=(await this.read('docker',['stats','--no-stream','--no-trunc','--format','{{json .}}',...ids],{timeout:10000})).split(/\r?\n/).filter(Boolean).map(s=>parseStats(JSON.parse(s)));
    const inspected=await this.inspect(ids),lookup=new Map(inspected.map(c=>[c.Id,c]));
    for(const c of stats){
      const original=lookup.get(c.id);if(!original)fail('CONTAINER_RACE');
      c.service=original.Config.Labels['com.docker.compose.service'];c.oom=original.State.OOMKilled;
      const expected=this.quotas?.[c.service]??(['backend','postgres','k6'].includes(c.service)?[2,c.service==='k6'?POLICY.k6Memory:POLICY.appMemory]:null);
      if(expected){
        if(original.HostConfig.NanoCpus!==expected[0]*1e9||original.HostConfig.Memory!==expected[1])fail('EFFECTIVE_QUOTAS');
      }
    }
    return {at:Date.now(),windowsAvailable:this.lastHost.windows.available,wslAvailable:this.lastHost.wsl.available,
      host:this.lastHost,containers:stats,oom:stats.some(c=>c.oom)};
  }
  results(b){return join(this.root,'scripts/performance/results/exp2-capacity',b.condition);}
  listRuns(b){return existsSync(this.results(b))?readdirSync(this.results(b)).sort():[];}
  async prepare(b,dir){
    if(this.interrupted)fail('INTERRUPTED');
    await this.space();await this.verifyReference();
    assertIdentity({sha:await this.read('git',['rev-parse','HEAD']),kit:POLICY.kit,dirty:!!await this.read('git',['status','--porcelain'])});
    const current=await this.preflight();
    if(this.identity&&fingerprint(current)!==fingerprint(this.identity))fail('PREFLIGHT_DRIFT');
    const profile=JSON.parse(readFileSync(this.profile(b),'utf8'));copyFileSync(this.profile(b),join(dir,'profile.json'));
    await this.read('git',['check-ignore',`${INPUT}/operations.json`,`${INPUT}/samples.json`]);
    const args=['scripts/performance/block2/capacity-config.mjs',this.profile(b)];
    if(b.operation==='create_incident'){
      const name=b.name.startsWith('create-fixed')?'samples-10000.json':'pool-43750.json';
      writeFileSync(join(this.root,INPUT,'samples.json'),readFileSync(join(this.root,INPUT,name)));args.push(join(this.root,INPUT,'samples.json'));
    }
    args.push('--condition',b.condition);const config=await this.node(args);
    writeFileSync(join(this.root,INPUT,'operations.json'),config);writeFileSync(join(dir,'operations.json'),config);
    return {before:this.listRuns(b),profile};
  }
  async run(b,dir){
    if(this.interrupted)fail('INTERRUPTED');
    const result=await this.exec(this.bash,['--noprofile','--norc','scripts/performance/run.sh','exp2-capacity','3','--condition',b.condition,'--size','10000'],
      {timeout:0,log:join(dir,'runner.log'),runner:true});
    if(this.interrupted)fail('INTERRUPTED');if(result.code!==0)fail('RUNNER_EXIT_'+result.code);
  }
  async idle(){await this.node(['scripts/performance/kit/idle.mjs','--prometheus',this.prometheus,'--since',String(Math.floor(Date.now()/1000)),'--timeout','300'],{timeout:320000});}
  async cancel(ids=[]){
    this.interrupted=true;
    if(ids.length)await this.exec('docker',['stop','--time','2',...ids],{timeout:15000}).catch(()=>{});
    const child=this.runner;
    if(child){if(process.platform==='win32')await this.exec('taskkill.exe',['/PID',String(child.pid),'/T','/F'],{timeout:10000}).catch(()=>{});else child.kill('SIGTERM');}
  }
}
