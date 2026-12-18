import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { capacityExecution } from './kit-execution.mjs';

const directory = new URL('../../../docs/specs/search/009-capacidad-picos/campaign-v020/profiles/', import.meta.url);
test('pilot proposals respect frozen account budgets, JWT horizon and disjoint write partition bounds', () => {
  const files = readdirSync(directory).filter(name => name.endsWith('.json'));
  assert.equal(files.length, 6);
  for (const file of files) {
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
