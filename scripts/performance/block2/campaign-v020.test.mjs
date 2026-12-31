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
test('historical teacher VU levels remain unchanged while the current adapter separates map accounts', () => {
  const read = name => JSON.parse(readFileSync(new URL(name, directory), 'utf8'));
  assert.deepEqual(capacityExecution(read('create-closed.json')).levels.map(x => x.load), [10, 25, 50]);
  assert.deepEqual(capacityExecution(read('map-closed.json')).levels.map(x => x.load), [2, 5, 10]);
  for (const operation of ['map', 'create']) {
    const profile = read(`${operation}-closed.json`);
    profile.stages = [{ kind: 'ramp', durationSeconds: 15, target: 100 }, { kind: 'hold', durationSeconds: 120, target: 100 }];
    if (operation === 'create') {
      assert.throws(() => capacityExecution(profile), /Insufficient distinct volume accounts/);
    } else {
      // #414 permite compartir diez cuentas de mapa; los perfiles v0.2.0 no se editan.
      const binding = capacityExecution(profile);
      assert.equal(binding.budget, 100);
      assert.equal(binding.accountCount, 10);
      assert.equal(binding.accountsShared, true);
      assert.deepEqual(binding.levels.map(level => level.load), [100]);
    }
    assert.deepEqual([read(`${operation}-fixed.json`).rate, read(`${operation}-fixed-20.json`).rate,
      read(`${operation}-fixed-40.json`).rate], [10, 20, 40]);
  }
});
test('approved exploratory map rates use the same frozen account budget and observation duration', () => {
  const file = new URL('../../../docs/specs/search/009-capacidad-picos/campaign-v020/exploratory/map-ramping-160-320-640.json', import.meta.url);
  const profile = JSON.parse(readFileSync(file, 'utf8'));
  const execution = capacityExecution(profile);
  assert.equal(profile.purpose, 'pilot-proposal-not-official');
  assert.equal(profile.operation, 'map');
  assert.equal(execution.budget, 10);
  assert.deepEqual(execution.levels.map(x => x.load), [160, 320, 640]);
  assert.ok(execution.levels.every(x => x.measureSeconds === 120));
  assert.equal(Math.max(...Object.values(execution.scenarios).map(s =>
    Number.parseInt(s.startTime) + Number.parseInt(s.duration ?? s.stages[0].duration)
      + profile.gracefulStopSeconds)), 470);
  const shared = capacityExecution({ ...profile, maxVUs: 11 });
  assert.equal(shared.budget, 11);
  assert.equal(shared.accountCount, 10);
  assert.equal(shared.accountsShared, true);
  assert.deepEqual(shared.levels, execution.levels);
});
