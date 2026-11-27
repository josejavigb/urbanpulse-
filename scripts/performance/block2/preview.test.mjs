import test from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
const cli = fileURLToPath(new URL('./preview.mjs',import.meta.url));
const config = fileURLToPath(new URL('./examples.json',import.meta.url));

for (const profile of ['capacityVus','capacityConstant','capacityRamping','spikeMixed','spikeCreateControl']) {
  test('offline preview ' + profile + ' returns provisional JSON', () => {
    const result = spawnSync(process.execPath,[cli,'--config',config,'--profile',profile],{encoding:'utf8'});
    assert.equal(result.status,0,result.stderr);
    const plan=JSON.parse(result.stdout);
    assert.equal(plan.provisional,true);
    assert.equal(typeof plan.scenarios,'object');
    assert.equal(plan.results,undefined);
    assert.equal(plan.thresholds,undefined);
  });
}
test('no run mode, unknown profile or silent option fallback', () => {
  for(const args of [[], ['--run'], ['--config',config,'--profile','missing'],
    ['--config',config,'--profile','capacityVus','--unexpected','true']]) {
    const result=spawnSync(process.execPath,[cli,...args],{encoding:'utf8'});
    assert.notEqual(result.status,0);
    assert.equal(result.stdout,'');
  }
});
