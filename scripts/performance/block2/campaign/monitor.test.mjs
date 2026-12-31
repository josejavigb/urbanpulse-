import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Guard,watch } from './monitor.mjs';
import { EventEmitter } from 'node:events';
import { PassThrough } from 'node:stream';
import { mkdtempSync,rmSync,unlinkSync,mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
const sample = (at, extra = {}) => ({ at, windowsAvailable: 2 ** 30, wslAvailable: 2 ** 30, containers: [], ...extra });
test('SLO, VUs, Hikari y CPU alta no son fallos de infraestructura', () => {
  const g = new Guard();
  for (let at = 0; at <= 120000; at += 10000)
    assert.doesNotThrow(() => g.observe(sample(at, { slo: false, dropped: 200, cpu: 250, pending: 83 })));
});
test('el monitor procesa OOM tras --rm y cancela solo el k6 observado, con proceso Docker ficticio',async()=>{
  const dir=mkdtempSync(join(tmpdir(),'monitor-'));
  const child=new EventEmitter();child.stdout=new PassThrough();child.stderr=new PassThrough();child.kill=()=>child.emit('close',0);
  let cancelled;
  const rt={env:{},sample:async()=>sample(Date.now()),cancel:async ids=>{cancelled=ids;}};
  try{
    const m=await watch(rt,dir,{spawnEvents:()=>child});
    const emit=action=>child.stdout.write(JSON.stringify({Action:action,timeNano:Date.now()*1e6,Actor:{ID:'nuestro-k6',Attributes:{'com.docker.compose.project':'urbanpulse-exp2-v020','com.docker.compose.service':'k6'}}})+'\n');
    emit('create');emit('start');emit('oom');emit('die');
    assert.throws(()=>m.check(),/OOM/);assert.deepEqual(cancelled,['nuestro-k6']);await m.stop();
  }finally{rmSync(dir,{recursive:true,force:true});}
});
test('memoria requiere 60 segundos continuos y reinicia tras un hueco', () => {
  const g = new Guard();
  for (let at = 0; at < 60000; at += 10000) g.observe(sample(at, { windowsAvailable: 1 }));
  assert.throws(() => g.observe(sample(60000, { windowsAvailable: 1 })), /MEMORY/);
  const h = new Guard();
  h.observe(sample(0, { windowsAvailable: 1 })); h.failure(10000);
  h.observe(sample(20000, { windowsAvailable: 1 }));
  assert.doesNotThrow(() => h.observe(sample(30000)));
});
test('OOM, tres lecturas fallidas o más de 30 segundos sin vigilancia detienen', () => {
  assert.throws(() => new Guard().observe(sample(0, { oom: true })), /OOM/);
  const g = new Guard(); g.observe(sample(0)); g.failure(5000); g.failure(10000);
  assert.throws(() => g.failure(15000), /MONITOR/);
  const h = new Guard(); h.observe(sample(0));
  assert.throws(() => h.observe(sample(31001)), /GAP/);
});
test('la memoria se sigue por contenedor, no acumula entre recreaciones', () => {
  const g = new Guard();
  for (let at = 0; at <= 70000; at += 10000) g.observe(sample(at, {
    containers: [{ id: at < 40000 ? 'a' : 'b', memory: 99, limit: 100 }],
  }));
});
test('regresión: la guarda de memoria detiene el monitor real, no se confunde con un fallo de lectura',async()=>{
  const dir=mkdtempSync(join(tmpdir(),'memory-watch-')),queue=[];
  const child=new EventEmitter();child.stdout=new PassThrough();child.stderr=new PassThrough();child.kill=()=>child.emit('close',0);
  let at=0,cancelled=false,m;
  const rt={env:{},sample:async()=>sample(at,{windowsAvailable:1}),cancel:async()=>{cancelled=true;}};
  try{
    m=await watch(rt,dir,{spawnEvents:()=>child,schedule:fn=>{queue.push(fn);return 1;},clearScheduled:()=>{},now:()=>at});
    for(at=10000;at<=60000;at+=10000){queue.shift()();await new Promise(setImmediate);}
    assert.throws(()=>m.check(),/MEMORY_SUSTAINED/);assert.equal(cancelled,true);
  }finally{if(m)await m.stop();rmSync(dir,{recursive:true,force:true});}
});
test('regresión: tres datos de contenedor inválidos detienen el monitor sin reiniciar su contador',async()=>{
  const dir=mkdtempSync(join(tmpdir(),'invalid-watch-')),queue=[];
  const child=new EventEmitter();child.stdout=new PassThrough();child.stderr=new PassThrough();child.kill=()=>child.emit('close',0);
  let at=0,m;
  const rt={env:{},sample:async()=>sample(at,{containers:at?[{id:'bad',memory:0,limit:0}]:[]}),cancel:async()=>{}};
  try{
    m=await watch(rt,dir,{spawnEvents:()=>child,schedule:fn=>{queue.push(fn);return 1;},clearScheduled:()=>{},now:()=>at});
    for(at=5000;at<=15000;at+=5000){queue.shift()();await new Promise(setImmediate);}
    assert.throws(()=>m.check(),/MONITOR_FAILED/);
  }finally{if(m)await m.stop();rmSync(dir,{recursive:true,force:true});}
});
test('regresión: un archivo de eventos que no se puede escribir no impide cancelar',async()=>{
  const dir=mkdtempSync(join(tmpdir(),'events-io-'));
  const child=new EventEmitter();child.stdout=new PassThrough();child.stderr=new PassThrough();child.kill=()=>child.emit('close',0);
  let m,cancelled=false;
  const rt={env:{},sample:async()=>sample(Date.now()),cancel:async()=>{cancelled=true;}};
  try{
    m=await watch(rt,dir,{spawnEvents:()=>child});
    unlinkSync(join(dir,'events.log'));mkdirSync(join(dir,'events.log'));
    child.stdout.write(JSON.stringify({Action:'oom',timeNano:Date.now()*1e6,Actor:{ID:'nuestro',Attributes:{'com.docker.compose.project':'urbanpulse-exp2-v020','com.docker.compose.service':'k6'}}})+'\n');
    assert.throws(()=>m.check(),/EVENTS_IO/);assert.equal(cancelled,true);
  }finally{if(m)await m.stop();rmSync(dir,{recursive:true,force:true});}
});
