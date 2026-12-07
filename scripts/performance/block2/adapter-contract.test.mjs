import test from 'node:test';
import assert from 'node:assert/strict';
import { prepareIntegration } from './adapter-contract.mjs';

// Contrato de salida de #183, como fixture; no importa ni copia su generador.
const plan = {provisional:true,scenarios:{
 creates:{executor:'ramping-arrival-rate',exec:'createIncident',tags:{operation:'create'}},
 map:{executor:'ramping-arrival-rate',exec:'readMap',tags:{operation:'map'}},
},windows:[],adapterParameters:{}};
const refs=Object.fromEntries(['authenticationRef','baseUrlRef','usersRef','sloRef','telemetryRef',
  'datasetRef','samplesRef','restorationRef'].map(k=>[k,'fixture/'+k]));
test('compose injected hooks and thresholds without mutating or executing anything',()=>{
 const original=structuredClone(plan);
 const thresholds={'http_req_duration{operation:create}':['p(95)<10']}; // SLO exclusivamente sintético.
 const result=prepareIntegration(plan,{references:refs,execByOperation:{create:'kitCreate',map:'kitMap'},thresholds});
 assert.equal(result.bindingsComplete,true);
 assert.deepEqual(result.missingBindings,[]);
 assert.equal(result.options.scenarios.creates.exec,'kitCreate');
 assert.equal(result.options.scenarios.map.exec,'kitMap');
 assert.deepEqual(result.options.thresholds,thresholds);
 result.options.scenarios.map.exec='changed';
 assert.deepEqual(plan,original);
 assert.equal(result.executionEvidence,false);
});
test('missing bindings and SLO stay explicit, no thresholds invented',()=>{
 const result=prepareIntegration(plan);
 assert.equal(result.bindingsComplete,false);
 assert.ok(result.missingBindings.includes('authenticationRef'));
 assert.ok(result.missingBindings.includes('samplesRef'));
 assert.ok(result.missingBindings.includes('exec:create'));
 assert.ok(result.missingBindings.includes('thresholds'));
 assert.equal(Object.hasOwn(result.options,'thresholds'),false);
});
test('read-only plan needs no writing samples, still requires dataset and restoration provenance',()=>{
 const input={...plan,scenarios:{map:plan.scenarios.map}};
 const r=prepareIntegration(input);
 assert.equal(r.missingBindings.includes('samplesRef'),false);
 assert.ok(r.missingBindings.includes('datasetRef'));
 assert.ok(r.missingBindings.includes('restorationRef'));
});
test('reject unexpected refs, non-data callbacks and invalid hooks',()=>{
 assert.throws(()=>prepareIntegration(plan,{references:{token:'not-a-reference'}}));
 assert.throws(()=>prepareIntegration(plan,{references:{baseUrlRef:'https://example.invalid'}}));
 assert.throws(()=>prepareIntegration(plan,{execByOperation:{map:()=>{throw Error('must not execute');}}}));
 assert.throws(()=>prepareIntegration({provisional:true,scenarios:{}}));
 assert.throws(()=>prepareIntegration({...plan,scenarios:{bad:{tags:{operation:'unknown'}}}}));
});
