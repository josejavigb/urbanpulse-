import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { capacityExecution } from './kit-execution.mjs';
const directory = new URL('../../../docs/specs/search/009-capacidad-picos/campaign-v021/profiles/', import.meta.url);
const read = name => JSON.parse(readFileSync(new URL(name + '.json', directory), 'utf8'));

test('campaign uses eleven configurations and three repetitions without changing write budgets', () => {
  const files = readdirSync(directory).filter(name => name.endsWith('.json'));
  assert.equal(files.length, 11);
  let total = 0;
  for (const file of files) {
    const profile = read(file.slice(0, -5));
    assert.equal(profile.purpose, 'official-candidate-v021');
    const binding = capacityExecution(profile);
    total += Math.max(...Object.values(binding.scenarios).map(s =>
      Number.parseInt(s.startTime) + Number.parseInt(s.duration ?? s.stages[0].duration) + profile.gracefulStopSeconds));
    assert.equal(binding.accountsShared, profile.operation === 'map');
    assert.ok(binding.accountCount <= (profile.operation === 'map' ? 10 : 50));
    if (profile.operation === 'create') {
      for (const scenario of Object.values(binding.scenarios)) {
        const bound = Math.ceil(Number(scenario.tags.load)
          * (Number.parseInt(scenario.duration ?? scenario.stages[0].duration) + profile.gracefulStopSeconds));
        assert.ok(profile.samplesPerScenario >= bound, file);
      }
    }
  }
  assert.equal(total * 3, 9870);
});

test('fixed map profiles differ only in offered rate and use ten accounts for one hundred VUs', () => {
  const normalized = [40, 80, 160, 320].map(rate => {
    const profile = read('map-fixed-' + rate);
    assert.equal(profile.rate, rate);
    const binding = capacityExecution(profile);
    assert.equal(binding.budget, 100);
    assert.equal(binding.accountCount, 10);
    delete profile.rate;
    return profile;
  });
  for (const profile of normalized) assert.deepEqual(profile, normalized[0]);
  assert.deepEqual(capacityExecution(read('map-ramping')).levels.map(l => l.load), [40, 80, 160, 320]);
  assert.deepEqual(capacityExecution(read('map-closed')).levels.map(l => l.load), [10, 25, 50, 100]);
  assert.deepEqual(capacityExecution(read('create-closed')).levels.map(l => l.load), [10, 25, 50]);
});
