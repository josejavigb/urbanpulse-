import { test } from 'node:test';
import assert from 'node:assert/strict';
import { bytes, parseWsl, parseStats, ownedEvent, Runtime } from './host.mjs';
import { spawnSync } from 'node:child_process';
test('regresión Compose 5.1.1: app incluye backend y cuotas numéricas/string se verifican',async()=>{
  const rt=new Runtime({worktree:process.cwd(),baseline:process.cwd(),archive:process.cwd()});
  const services={
    backend:{cpus:2,mem_limit:'2147483648'},postgres:{cpus:2,mem_limit:'2147483648'},
    k6:{cpus:2,mem_limit:'4294967296'},prometheus:{cpus:.5,mem_limit:'536870912'},
    grafana:{cpus:.5,mem_limit:'402653184'},'postgres-exporter':{cpus:.25,mem_limit:'134217728'},
    mailpit:{cpus:.25,mem_limit:'134217728'},
  };
  let command;
  rt.read=async(name,args)=>{
    command={name,args};
    const selected={...services};
    if(!args.some((arg,i)=>arg==='--profile'&&args[i+1]==='app'))delete selected.backend;
    return JSON.stringify({services:selected});
  };
  assert.deepEqual((await rt.configuredServices()).services,services);
  assert.equal(command.name,'docker');
  for(const profile of ['app','loadtest','observability'])
    assert.ok(command.args.some((arg,i)=>arg==='--profile'&&command.args[i+1]===profile));
  assert.deepEqual(command.args.slice(-3),['config','--format','json']);
  // No se convierte la regresión en una excepción que permita cuotas distintas.
  services.backend.mem_limit='1073741824';
  await assert.rejects(rt.configuredServices(),/COMPOSE_QUOTAS/);
  services.backend.mem_limit='2147483648';services.k6.cpus=1;
  await assert.rejects(rt.configuredServices(),/COMPOSE_QUOTAS/);
});
test('Windows/WSL, CRLF y unidades Docker no pierden los límites', () => {
  assert.equal(bytes('2.934GiB'), 2.934 * 1024 ** 3);
  assert.equal(bytes('512MiB'),512*1024**2);
  assert.throws(()=>bytes('desconocido'));
  assert.equal(parseWsl('MemTotal: 10000 kB\r\nMemAvailable: 6000 kB\r\nSwapTotal: 0 kB\r\nSwapFree: 0 kB\r\npswpin 2\r\npswpout 3\r\n').available,6144000);
  assert.equal(parseStats({ID:'id',CPUPerc:'213.59%',MemUsage:'788.5MiB / 4GiB',PIDs:'9'}).cpu,213.59);
});
test('regresión: fallo al escribir runner.log se propaga sin excepción fuera de control',()=>{
  const code=`import {Runtime} from ${JSON.stringify(new URL('./host.mjs',import.meta.url).href)};
    const r=new Runtime({worktree:process.cwd(),baseline:process.cwd(),archive:process.cwd()});
    try { await r.exec(process.execPath,['-e','console.log("dato sintético")'],{log:process.cwd(),runner:true});process.exitCode=3; }
    catch(e){if(e.message==='LOG_IO')console.log('capturado');else process.exitCode=4;}`;
  const result=spawnSync(process.execPath,['--input-type=module','-e',code],{encoding:'utf8',timeout:5000});
  assert.equal(result.status,0);assert.match(result.stdout,/capturado/);
});
test('argumentos con espacios y caracteres de shell no se evalúan; timeout queda registrado',async()=>{
  const rt=new Runtime({worktree:process.cwd(),baseline:process.cwd(),archive:process.cwd()});
  const path='C:/ruta con espacios/$(literal).txt';
  const output=await rt.json(process.execPath,['-e','console.log(JSON.stringify(process.argv.slice(1)))',path]);
  assert.deepEqual(output,[path]);
  assert.deepEqual(await rt.json(process.execPath,['-e','console.error("advertencia inocua");console.log(JSON.stringify({ok:true}))']),{ok:true});
  await assert.rejects(rt.read(process.execPath,['-e','setTimeout(()=>{},60000)'],{timeout:20}),/TIMEOUT/);
});
test('eventos se restringen al proyecto y no conservan atributos sensibles', () => {
  const e={Action:'oom',timeNano:1000000000,Actor:{ID:'a',Attributes:{'com.docker.compose.project':'urbanpulse-exp2-v020','com.docker.compose.service':'k6',secret:'no conservar'}}};
  assert.deepEqual(ownedEvent(e),{action:'oom',id:'a',service:'k6',at:1,exit:null});
  e.Actor.Attributes['com.docker.compose.project']='otro'; assert.equal(ownedEvent(e),null);
});
test('regresión: las cuotas efectivas de observabilidad también se verifican',async()=>{
  const rt=new Runtime({worktree:process.cwd(),baseline:process.cwd(),archive:process.cwd()});
  rt.lastHost={at:Date.now(),windows:{available:1024**3},wsl:{available:1024**3}};
  rt.quotas={prometheus:[.5,512*1024**2]};
  rt.read=async(command,args)=>args[0]==='ps'?'prom':JSON.stringify({ID:'prom',CPUPerc:'10%',MemUsage:'10MiB / 512MiB',PIDs:'3'});
  rt.inspect=async()=>[{Id:'prom',Config:{Labels:{'com.docker.compose.service':'prometheus'}},State:{OOMKilled:false},HostConfig:{NanoCpus:1e9,Memory:512*1024**2}}];
  await assert.rejects(rt.sample(),/EFFECTIVE_QUOTAS/);
});
