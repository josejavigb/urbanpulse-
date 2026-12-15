import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { buildScenarioPlan, phaseAt } from './scenarios.mjs';

const examples = JSON.parse(readFileSync(new URL('./examples.json', import.meta.url))).profiles;

for (const name of ['capacityVus', 'capacityConstant', 'capacityRamping']) {
  test(name + ': one operation and correct executor without changing input', () => {
    const config = structuredClone(examples[name]);
    const original = structuredClone(config);
    const plan = buildScenarioPlan(config);
    assert.equal(plan.provisional, true);
    assert.equal(Object.keys(plan.scenarios).length, 1);
    assert.equal(plan.scenarios.capacity.executor, config.model);
    assert.equal(plan.scenarios.capacity.exec, 'readMap');
    assert.equal(plan.scenarios.capacity.tags.operation, 'map');
    assert.deepEqual(config, original);
    assert.equal(plan.windows.at(-1).endSeconds, 60);
  });
}
test('capacity create profile changes only operation hook', () => {
  const config = { ...examples.capacityConstant, operation: 'create' };
  assert.equal(buildScenarioPlan(config).scenarios.capacity.exec, 'createIncident');
});
test('arrival VU budgets are preserved and never inferred from HTTP percentiles', () => {
  const plan = buildScenarioPlan(examples.capacityRamping);
  assert.equal(plan.scenarios.capacity.preAllocatedVUs, 4);
  assert.equal(plan.scenarios.capacity.maxVUs, 8);
  assert.equal(plan.scenarios.capacity.timeUnit, '1s');
});
test('spike has two synchronized scenarios and independent VU budgets', () => {
  const plan = buildScenarioPlan(examples.spikeMixed);
  assert.deepEqual(Object.keys(plan.scenarios), ['creates', 'map']);
  assert.deepEqual(plan.scenarios.creates.stages.map(s => s.duration), ['20s','5s','20s','5s','40s']);
  assert.deepEqual(plan.scenarios.map.stages.map(s => s.duration), ['20s','5s','20s','5s','40s']);
  assert.equal(plan.scenarios.creates.maxVUs, 8);
  assert.equal(plan.scenarios.map.maxVUs, 12);
  assert.equal(plan.scenarios.creates.startTime, '0s');
  assert.equal(plan.scenarios.map.startTime, '0s');
  assert.deepEqual(plan.scenarios.creates.stages.map(s => s.target), [1,4,4,1,1]);
  assert.deepEqual(plan.scenarios.map.stages.map(s => s.target), [1,8,8,1,1]);
});
test('control retains all creation load and fixes map at its baseline', () => {
  const mixed = buildScenarioPlan(examples.spikeMixed);
  const control = buildScenarioPlan(examples.spikeCreateControl);
  assert.deepEqual(mixed.scenarios.creates, control.scenarios.creates);
  assert.deepEqual(mixed.windows, control.windows);
  assert.deepEqual(control.scenarios.map.stages.map(s => s.target), [1,1,1,1,1]);
});
test('phase boundaries are half-open and grace is not recovery', () => {
  const { windows } = buildScenarioPlan(examples.spikeMixed);
  assert.equal(phaseAt(windows, 0), 'baseline');
  assert.equal(phaseAt(windows, 20), 'ramp-up');
  assert.equal(phaseAt(windows, 25), 'spike');
  assert.equal(phaseAt(windows, 45), 'ramp-down');
  assert.equal(phaseAt(windows, 50), 'recovery');
  assert.equal(phaseAt(windows, 90), null);
  assert.throws(() => phaseAt(windows, -1));
});
for (const [field, value] of [['rate',0], ['rate',1.5], ['durationSeconds',0], ['maxVUs',3],
  ['preAllocatedVUs',0], ['gracefulStopSeconds',-1], ['operation','unknown'], ['model','unknown']]) {
  test('reject invalid capacity ' + field + '=' + value, () => {
    assert.throws(() => buildScenarioPlan({ ...examples.capacityConstant, [field]: value }));
  });
}
test('reject missing config, unknown experiment, malformed or decreasing stages', () => {
  assert.throws(() => buildScenarioPlan(null));
  assert.throws(() => buildScenarioPlan({ experiment: 9 }));
  for (const stages of [[], [{kind:'ramp', durationSeconds:1, target:2}],
    [{kind:'hold',durationSeconds:1,target:2}], [{kind:'ramp',durationSeconds:1,target:0}]]) {
    assert.throws(() => buildScenarioPlan({ ...examples.capacityVus, stages }));
  }
});
test('reject invalid spike duration, rate, variant and VU budgets', () => {
  for (const config of [
    {...examples.spikeMixed, variant:'unknown'},
    {...examples.spikeMixed, phases:{...examples.spikeMixed.phases, recoverySeconds:0}},
    {...examples.spikeMixed, create:{...examples.spikeMixed.create, spikeRate:0}},
    {...examples.spikeMixed, map:{...examples.spikeMixed.map, maxVUs:1}},
  ]) assert.throws(() => buildScenarioPlan(config));
});
