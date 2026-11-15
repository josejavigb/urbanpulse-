import test from 'node:test';
import assert from 'node:assert/strict';
import { validateSamples, createPayload } from './payloads.mjs';

// Fixtures sintéticas para validar estructuras; no acreditan distribución municipal.
const samples = [
  {id:'fixture-a',categoryId:4,latitude:36.7213,longitude:-4.4214},
  {id:'fixture-b',categoryId:5,latitude:36.73,longitude:-4.45},
];
const context = {runId:'synthetic-r01',scenarioId:'creates',iteration:0};

test('distinct global indices produce distinct payloads without mutation', () => {
  const before = structuredClone(samples);
  assert.equal(validateSamples(samples), true);
  const a = createPayload(samples, context);
  const b = createPayload(samples, {...context,iteration:1});
  assert.notEqual(a.title, b.title);
  assert.notEqual(a.latitude, b.latitude);
  assert.equal(a.categoryId, 4);
  assert.equal(a.locationSource, 'MAP');
  assert.match(a.description, /sintético/);
  assert.deepEqual(samples,before);
  assert.deepEqual(createPayload(samples,context),a);
  assert.notEqual(createPayload(samples,{...context,runId:'synthetic-r02'}).title,a.title);
  assert.notEqual(createPayload(samples,{...context,scenarioId:'capacity'}).title,a.title);
});
test('never wrap a depleted sample pool or reuse on invalid indices', () => {
  for (const iteration of [-1, 0.5, 2, Number.MAX_SAFE_INTEGER + 1]) {
    assert.throws(() => createPayload(samples,{...context,iteration}));
  }
});
test('reject invalid trace identifiers', () => {
  for (const runId of ['', 'x'.repeat(33), 'contains spaces', null]) {
    assert.throws(() => createPayload(samples,{...context,runId}));
  }
});
test('reject duplicate identity or coordinates, missing samples and invalid category/location', () => {
  for (const values of [[], null, [samples[0],samples[0]],
    [samples[0],{...samples[1],id:samples[0].id}],
    [samples[0],{...samples[1],latitude:samples[0].latitude,longitude:samples[0].longitude}],
    [{...samples[0],latitude:NaN}], [{...samples[0],longitude:Infinity}],
    [{...samples[0],latitude:91}], [{...samples[0],categoryId:0}], [{...samples[0],id:''}],
  ]) assert.throws(() => validateSamples(values));
});
