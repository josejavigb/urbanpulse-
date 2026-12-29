import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

test('regression: actual k6 setup authenticates ten operators for one hundred map VUs', () => {
  const script = `
    import assert from 'node:assert/strict';
    import { readFileSync } from 'node:fs';
    import { SourceTextModule, SyntheticModule, createContext } from 'node:vm';
    import { capacityExecution } from './kit-execution.mjs';
    import { accountSet, accountFor } from '../kit/accounts.mjs';
    const profile = { experiment: 2, operation: 'map', model: 'constant-arrival-rate',
      rate: 320, durationSeconds: 120, preAllocatedVUs: 50, maxVUs: 100, gracefulStopSeconds: 5 };
    let authenticated;
    const requests = [];
    const context = createContext({ __ENV: { OPERATION: 'incident_map' }, __VU: 1,
      open: () => JSON.stringify({ parameters: { profile, box: {} } }) });
    const modules = {
      'k6/execution': { default: { scenario: { name: 'capacity_0_measure' } } },
      'k6/crypto': { sha256: () => { throw Error('Map must not read write samples'); } },
      '../kit/config.js': { config: { experiment: 'exp2-capacity', accounts: 'volume', condition: 'base', repetition: 1 } },
      '../kit/accounts.mjs': { accountSet },
      '../kit/auth.js': { loginAll: set => { authenticated = set; return { operator: set.operator.map(a => a.email) }; },
        tokenFor: (tokens, role) => accountFor(tokens[role], context.__VU) },
      '../kit/operations.js': { incidentMap: token => requests.push(token), createIncident: () => { throw Error('Unexpected create'); } },
      '../kit/pacing.js': { paced: (_seconds, action) => action() },
      '../kit/scenarios.mjs': { buildOptions: options => ({ ...options, thresholds: {} }) },
      '../kit/summary.js': { handleSummaryTo: () => () => ({}) },
      './kit-execution.mjs': { capacityExecution },
      './payloads.mjs': { createPayload: () => {}, validateSamples: () => { throw Error('Unexpected pool'); } },
    };
    const module = new SourceTextModule(readFileSync('./capacity.js', 'utf8'), { context });
    await module.link(name => {
      const exports = modules[name];
      assert.ok(exports, name);
      return new SyntheticModule(Object.keys(exports), function () {
        for (const [key, value] of Object.entries(exports)) this.setExport(key, value);
      }, { context });
    });
    await module.evaluate();
    assert.equal(authenticated, undefined);
    const data = module.namespace.setup();
    assert.equal(authenticated.operator.length, 10);
    assert.equal(Object.keys(authenticated).length, 1);
    assert.equal(module.namespace.options.scenarios.capacity_0_measure.maxVUs, 100);
    for (let vu = 1; vu <= 100; vu++) { context.__VU = vu; module.namespace.run(data); }
    assert.equal(requests.length, 100);
    assert.equal(new Set(requests).size, 10);
    assert.equal(requests[0], requests[10]);
    assert.equal(requests[9], requests[99]);
  `;
  const result = spawnSync(process.execPath, ['--experimental-vm-modules', '--input-type=module', '-e', script],
    { cwd: fileURLToPath(new URL('.', import.meta.url)), encoding: 'utf8' });
  assert.equal(result.status, 0, result.stderr);
});
