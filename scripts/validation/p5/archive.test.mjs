import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname, win32 } from 'node:path';
import * as archive from './archive.mjs';
import { Runtime } from './runtime.mjs';
import { hash } from './core.mjs';

for (const directory of ['E:/UrbanPulse P5/archives/prueba-123', 'E:\\UrbanPulse P5\\archives\\prueba-123']) {
 test('regression: tar no recibe una unidad Windows como destino remoto: '+directory, {tag:'regression'}, async()=>{
  let invocation;
  const runtime={command:async(bin,args,options)=>{invocation={bin,args,options};}};
  await archive.compress(runtime,directory,win32);
  assert.equal(invocation.bin,'tar');
  assert.deepEqual(invocation.args,['-czf','prueba-123.tar.gz','-C','prueba-123','.']);
  assert.equal(win32.normalize(invocation.options.cwd),'E:\\UrbanPulse P5\\archives');
  assert.equal(invocation.options.recovery,true);
  assert.equal(invocation.options.timeout,180000);
  assert.ok(invocation.args.every(arg=>!arg.includes(':')));
 });
}

test('regression: archivo relativo real conserva manifiesto, contenido y originales', {tag:'regression'}, async()=>{
 const root=mkdtempSync(join(tmpdir(),'p5-archivo-'));
 try{
  const source=join(root,'fuente'),sealed=join(root,'evidencias con espacios','prueba-123');
  mkdirSync(source);writeFileSync(join(source,'report.json'),JSON.stringify({result:'pendiente',detail:'Málaga'}));
  const original=hash(join(source,'report.json'));
  archive.seal(source,sealed);
  const runtime=new Runtime(root);
  await archive.compress(runtime,sealed);
  const extracted=join(dirname(sealed),'extraido');mkdirSync(extracted);
  await runtime.command('tar',['-xzf','prueba-123.tar.gz','-C','extraido'],{cwd:dirname(sealed)});
  assert.equal(hash(join(extracted,'report.json')),original);
  assert.equal(hash(join(source,'report.json')),original);
  const manifest=JSON.parse(readFileSync(join(extracted,'manifest.json'),'utf8'));
  assert.deepEqual(manifest.files,[{name:'report.json',sha:original}]);
 }finally{rmSync(root,{recursive:true,force:true});}
});
