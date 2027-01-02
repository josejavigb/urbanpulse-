import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { saveState, readState, lock } from './state.mjs';
test('checkpoint íntegro y exclusivo; corrupción no se toma por campaña nueva', () => {
  const dir = mkdtempSync(join(tmpdir(), 'campaign-'));
  try {
    const release = lock(dir);
    assert.throws(() => lock(dir), /LOCK/);
    saveState(dir, { schema: 1, fingerprint: 'a', batches: {} });
    assert.equal(readState(dir).fingerprint, 'a');
    writeFileSync(join(dir, 'state.json'), '{');
    assert.throws(() => readState(dir), /STATE/);
    release();
    lock(dir)();
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
