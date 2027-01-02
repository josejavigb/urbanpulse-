import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { cleanEnv, privateConfig, assertConfig, scan, atomic, reconcile, assertPaths, validationMode } from './core.mjs';
test('modos de comprobación dirigida rechazan ambigüedad e ids inválidos',()=>{
 assert.deepEqual(validationMode({}),{kind:'full'});
 assert.deepEqual(validationMode({'diagnostics-only':true}),{kind:'diagnostics'});
 assert.deepEqual(validationMode({'check-selection':'4'}),{kind:'selection',incidentId:4});
 for(const id of ['0','-1','1.5','abc','9007199254740992'])assert.throws(()=>validationMode({'check-selection':id}),/MODE_/);
 assert.throws(()=>validationMode({'diagnostics-only':true,'check-selection':'4'}),/MODE_/);
});
test('regression: rutas de evidencias Exp2 nunca son destino',{tag:'regression'},()=>{
 assert.throws(()=>assertPaths('/tmp/own','E:/UrbanPulse-exp2-v021-auto-attempt3','/tmp/tools'),/ISOLATION/);
 assert.throws(()=>assertPaths('/tmp/own','/tmp/own/data','/tmp/tools'),/ISOLATION/);
 assert.throws(()=>assertPaths('/tmp/tools/sub','/tmp/evidence','/tmp/tools'),/ISOLATION/);
 assertPaths('/tmp/own','/tmp/evidence','/tmp/tools');
});
test('no hereda configuración de Exp2',()=>{
 const e=cleanEnv({PATH:'x',DB_NAME:'urbanpulse_bench',COMPOSE_FILE:'old',JWT_SECRET:'old',BACKEND_ATTACHMENTS_VOLUME:'photos',SPRING_PROFILES_ACTIVE:'perf'});
 assert.deepEqual(e,{PATH:'x',MSYS_NO_PATHCONV:'1',COMPOSE_PARALLEL_LIMIT:'1'});
});
test('configuración privada exclusiva y secretos independientes',()=>{
 const d=mkdtempSync(join(tmpdir(),'p5-config-')),file=join(d,'.env');privateConfig(file,'JWT_PRIVATE_KEY=\nAEMET_API_KEY=\n');
 const before=readFileSync(file,'utf8');assert.match(before,/EXTERNAL_DATA_URBAN_ENABLED=false/);assert.match(before,/EXTERNAL_DATA_AEMET_ENABLED=false/);
 assert.throws(()=>privateConfig(file,''),/EXISTS/);assert.equal(readFileSync(file,'utf8'),before);
 const values=Object.fromEntries(before.split('\n').filter(l=>l.includes('=')).map(l=>l.split('=')));
 assert.notEqual(values.AUDIT_SERVICE_KEY,values.EXTERNAL_DATA_SERVICE_KEY);
});
test('rechaza secretos en evidencias',()=>{
 for(const s of ['JWT_SECRET=abc','AEMET_API_KEY=x','https://x?signature=a','-----BEGIN PRIVATE KEY-----','eyJabcdef.abcdef.abcdef'])assert.throws(()=>scan(s),/SECRET/);
 scan('{"result":"pending"}');
});
test('regression: secretos con claves JSON tampoco se archivan',{tag:'regression'},()=>{
 for(const key of ['AEMET_API_KEY','AUDIT_SERVICE_KEY','EXTERNAL_DATA_SERVICE_KEY','JWT_PRIVATE_KEY'])assert.throws(()=>scan(JSON.stringify({[key]:'private-value'})),/SECRET/);
});
test('checkpoint atómico conserva datos',()=>{
 const d=mkdtempSync(join(tmpdir(),'p5-state-'));atomic(join(d,'state.json'),{schema:1});assert.equal(JSON.parse(readFileSync(join(d,'state.json'))).schema,1);
});
test('reconciliar alta incierta: nunca repetir ciegamente',()=>{
 assert.equal(reconcile([{id:4,title:'own'}],'own'),4);
 assert.throws(()=>reconcile([],'own'),/AMBIGUOUS/);assert.throws(()=>reconcile([{id:1,title:'own'},{id:2,title:'own'}],'own'),/AMBIGUOUS/);
});
test('config con recursos de Exp2 no permite mutaciones',()=>{
 assert.throws(()=>assertConfig({services:{backend:{container_name:'urbanpulse-backend'}}}),/ISOLATION/);
});
