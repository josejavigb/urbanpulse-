import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { capacityExecution, bindKitPoints } from './kit-execution.mjs';
import { capacityConfig } from './capacity-config.mjs';
const examples = JSON.parse(readFileSync(new URL('./examples.json', import.meta.url))).profiles;
test('regression: real k6 executor counters inherit declared scenario tags without requiring any HTTP response', () => {
  const { scenarios } = capacityExecution(examples.capacityConstant);
  const point = { metric: 'dropped_iterations', time: 10000, value: 3, tags: { scenario: 'capacity_0_measure' } };
  const [bound] = bindKitPoints([point], scenarios);
  assert.equal(bound.tags.operation, 'incident_map');
  assert.equal(bound.tags.phase, 'measure');
  assert.equal(bound.tags.load, '2');
  assert.equal(point.tags.load, undefined);
  assert.throws(() => bindKitPoints([{ ...point, tags: { ...point.tags, load: '999' } }], scenarios), /Contradictory/);
  assert.throws(() => bindKitPoints([{ ...point, tags: { scenario: 'unknown' } }], scenarios), /Unknown scenario/);
});
test('real kit binding separates ramps from holds and records load and duration by scenario', () => {
  for (const profile of ['capacityVus', 'capacityConstant', 'capacityRamping']) {
    const result = capacityExecution(examples[profile], { experiment: 'exp2-capacity', condition: 'base', repetition: '1' });
    assert.ok(result.levels.length);
    for (const level of result.levels) {
      const s = result.scenarios[level.scenario];
      assert.equal(s.tags.operation, 'incident_map');
      assert.equal(s.tags.phase, 'measure');
      assert.equal(s.tags.stable, 'true');
      assert.equal(Number(s.tags.load), level.load);
      assert.equal(s.duration, level.measureSeconds + 's');
    }
    assert.equal(result.scenarios.capacity_warmup.tags.phase, 'warmup');
    assert.equal(result.warmupPacingSeconds, 1);
    assert.ok(Object.values(result.scenarios).filter(s => s.tags.stable === 'false')
      .every(s => ['ramp', 'warmup'].includes(s.tags.phase)));
  }
});
test('configuration for the shared runner records exact levels and never supplies fabricated write samples', () => {
  const c = capacityConfig(examples.capacityConstant);
  assert.equal(c.script, '../block2/capacity.js');
  assert.deepEqual(c.conditions.base.operations, ['incident_map']);
  assert.equal(c.parameters.capacity.levels[0].measureSeconds, 60);
  assert.throws(() => capacityConfig({ ...examples.capacityConstant, operation: 'create' }), /Pool/);
  const p = { ...examples.capacityConstant, operation: 'create', samplesPerScenario: 1 };
  const samples = [1, 2].map(n => ({ id: 'synthetic-' + n, latitude: 36.72 + n * .001, longitude: -4.42, categoryId: 1 }));
  assert.match(capacityConfig(p, samples).parameters.samplesFingerprint, /^[a-f0-9]{64}$/);
  assert.throws(() => capacityConfig({ ...p, samplesPerScenario: 2 }, samples), /Insufficient/);
});
test('volume accounts are never silently reused when the VU budget exceeds available distinct accounts', () => {
  assert.throws(() => capacityExecution({ ...examples.capacityConstant, maxVUs: 11 }), /accounts/);
  assert.doesNotThrow(() => capacityExecution({ ...examples.capacityConstant, operation: 'create', maxVUs: 50 }));
  assert.throws(() => capacityExecution({ ...examples.capacityConstant, operation: 'create', maxVUs: 51 }), /accounts/);
});
test('all stage boundaries include the previous graceful stop and enforce the kit JWT horizon', () => {
  const { scenarios } = capacityExecution(examples.capacityVus);
  const list = Object.values(scenarios);
  assert.equal(list[2].startTime, '50s');
  assert.throws(() => capacityExecution({ ...examples.capacityConstant, durationSeconds: 3600 }), /50 minutes/);
});
