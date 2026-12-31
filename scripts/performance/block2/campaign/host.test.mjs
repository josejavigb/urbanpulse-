import { test } from 'node:test';
import assert from 'node:assert/strict';
import { bytes, parseWsl, parseStats, ownedEvent, Runtime } from './host.mjs';
test('Windows/WSL, CRLF y unidades Docker no pierden los límites', () => {
  assert.equal(bytes('2.934GiB'), 2.934 * 1024 ** 3);
  assert.equal(bytes('512MiB'),512*1024**2);
  assert.throws(()=>bytes('desconocido'));
  assert.equal(parseWsl('MemTotal: 10000 kB\r\nMemAvailable: 6000 kB\r\nSwapTotal: 0 kB\r\nSwapFree: 0 kB\r\npswpin 2\r\npswpout 3\r\n').available,6144000);
  assert.equal(parseStats({ID:'id',CPUPerc:'213.59%',MemUsage:'788.5MiB / 4GiB',PIDs:'9'}).cpu,213.59);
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
