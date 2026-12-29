import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { capacityExecution, bindKitPoints } from './kit-execution.mjs';
import { capacityConfig } from './capacity-config.mjs';
const examples = JSON.parse(readFileSync(new URL('./examples.json', import.meta.url))).profiles;
test('named conditions are generated directly and unsafe output paths are rejected', () => {
  const c = capacityConfig(examples.capacityConstant, null, 'map-arrival-fixed');
  assert.deepEqual(Object.keys(c.conditions), ['map-arrival-fixed']);
  assert.deepEqual(c.conditions['map-arrival-fixed'].operations, ['incident_map']);
  for (const name of ['', '../outside', '/absolute', 'two words', '__proto__']) {
    assert.throws(() => capacityConfig(examples.capacityConstant, null, name), /condition/);
  }
});
test('CLI accepts an explicit condition without requiring a write pool for map', () => {
  const cli = fileURLToPath(new URL('./capacity-config.mjs', import.meta.url));
  const dir = mkdtempSync(join(tmpdir(), 'capacity-condition-'));
  try {
    const profile = join(dir, 'profile.json');
    writeFileSync(profile, JSON.stringify(examples.capacityConstant));
    const result = spawnSync(process.execPath, [cli, profile, '--condition', 'map-fixed'], { encoding: 'utf8' });
    assert.equal(result.status, 0, result.stderr);
    assert.deepEqual(Object.keys(JSON.parse(result.stdout).conditions), ['map-fixed']);
    const invalid = spawnSync(process.execPath, [cli, profile, '--condition'], { encoding: 'utf8' });
    assert.equal(invalid.status, 2);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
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
test('regression: map VUs share at most ten accounts while write accounts remain distinct', () => {
  for (const budget of [8, 10, 11, 50, 100]) {
    const binding = capacityExecution({ ...examples.capacityConstant, maxVUs: budget });
    assert.equal(binding.budget, budget);
    assert.equal(binding.accountCount, Math.min(budget, 10));
    assert.equal(binding.accountsShared, budget > 10);
  }
  assert.doesNotThrow(() => capacityExecution({ ...examples.capacityConstant, operation: 'create', maxVUs: 50 }));
  assert.throws(() => capacityExecution({ ...examples.capacityConstant, operation: 'create', maxVUs: 51 }), /accounts/);
  const create = capacityExecution({ ...examples.capacityConstant, operation: 'create', maxVUs: 50 });
  assert.equal(create.accountCount, 50);
  assert.equal(create.accountsShared, false);
});
test('regression: both ramping models retain their VU budget independently from map accounts', () => {
  const vus = structuredClone(examples.capacityVus);
  vus.stages = [{ kind: 'ramp', durationSeconds: 15, target: 100 }, { kind: 'hold', durationSeconds: 120, target: 100 }];
  const ramping = { ...examples.capacityRamping, preAllocatedVUs: 50, maxVUs: 100 };
  for (const profile of [vus, ramping]) {
    const binding = capacityExecution(profile);
    assert.equal(binding.budget, 100);
    assert.equal(binding.accountCount, 10);
    assert.equal(binding.accountsShared, true);
  }
});
test('regression: generated manifest records VU budget and account sharing explicitly', () => {
  const config = capacityConfig({ ...examples.capacityConstant, maxVUs: 100 });
  assert.deepEqual(config.parameters.capacity.accounts, { role: 'operator', count: 10, shared: true });
  assert.equal(config.parameters.capacity.vuBudget, 100);
});
test('all stage boundaries include the previous graceful stop and enforce the kit JWT horizon', () => {
  const { scenarios } = capacityExecution(examples.capacityVus);
  const list = Object.values(scenarios);
  assert.equal(list[2].startTime, '50s');
  assert.throws(() => capacityExecution({ ...examples.capacityConstant, durationSeconds: 3600 }), /50 minutes/);
});
