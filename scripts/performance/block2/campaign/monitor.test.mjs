import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Guard,watch } from './monitor.mjs';
import { EventEmitter } from 'node:events';
import { PassThrough } from 'node:stream';
import { mkdtempSync,rmSync } from 'node:fs';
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
