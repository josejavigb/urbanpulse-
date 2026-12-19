import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { capacityExecution } from './kit-execution.mjs';

const directory = new URL('../../../docs/specs/search/009-capacidad-picos/campaign-v020/profiles/', import.meta.url);
const profiles = readdirSync(directory).filter(name => name.endsWith('.json'));
test('hardware proposals respect frozen accounts, JWT horizon and disjoint write partition bounds', () => {
  assert.equal(profiles.length, 10);
  for (const file of profiles) {
    const profile = JSON.parse(readFileSync(new URL(file, directory), 'utf8'));
    const binding = capacityExecution(profile);
    assert.equal(profile.purpose, 'pilot-proposal-not-official');
    assert.ok(binding.levels.length);
    assert.ok(binding.budget <= (profile.operation === 'map' ? 10 : 50));
    if (profile.operation === 'create') {
      for (const scenario of Object.values(binding.scenarios)) {
        const seconds = Number.parseInt(scenario.duration ?? scenario.stages[0].duration);
        const load = Number(scenario.tags.load);
        const bound = Math.ceil(load * (seconds + profile.gracefulStopSeconds));
        assert.ok(profile.samplesPerScenario >= bound, `${file}: partition must include graceful stop`);
      }
    }
  }
});
test('regression: fixed-rate profiles differ only in offered rate for frozen campaign comparability', () => {
  for (const operation of ['map', 'create']) {
    const read = suffix => {
      const p = JSON.parse(readFileSync(new URL(`${operation}-fixed${suffix}.json`, directory), 'utf8'));
      delete p.rate;
      return p;
    };
    assert.deepEqual(read(''), read('-20'));
    assert.deepEqual(read(''), read('-40'));
  }
});
test('teacher VU levels are represented only within the frozen account budget', () => {
  const read = name => JSON.parse(readFileSync(new URL(name, directory), 'utf8'));
  assert.deepEqual(capacityExecution(read('create-closed.json')).levels.map(x => x.load), [10, 25, 50]);
  assert.deepEqual(capacityExecution(read('map-closed.json')).levels.map(x => x.load), [2, 5, 10]);
  for (const operation of ['map', 'create']) {
    const profile = read(`${operation}-closed.json`);
    profile.stages = [{ kind: 'ramp', durationSeconds: 15, target: 100 }, { kind: 'hold', durationSeconds: 120, target: 100 }];
    assert.throws(() => capacityExecution(profile), /Insufficient distinct volume accounts/);
    assert.deepEqual([read(`${operation}-fixed.json`).rate, read(`${operation}-fixed-20.json`).rate,
      read(`${operation}-fixed-40.json`).rate], [10, 20, 40]);
  }
});
