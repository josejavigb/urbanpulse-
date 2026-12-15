import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { analyzeFiles } from './kit-results-cli.mjs';

test('CLI filters official operation and preserves empty input without fabricating evidence', () => {
  const dir = mkdtempSync(join(tmpdir(), 'p5-kit-cli-'));
  try {
    const file = join(dir, 'windows.json');
    writeFileSync(file, '[]');
    assert.deepEqual(analyzeFiles(['windows', '--input', file, '--operation', 'incident_map']), []);
    const result = spawnSync(process.execPath, [new URL('./kit-results-cli.mjs', import.meta.url).pathname,
      'windows', '--input', file, '--operation', 'incident_map'], { encoding: 'utf8' });
    assert.equal(result.status, 0);
    assert.deepEqual(JSON.parse(result.stdout), []);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('CLI fails with code 2 on missing manifest and does not print fake result JSON', () => {
  const result = spawnSync(process.execPath, [new URL('./kit-results-cli.mjs', import.meta.url).pathname,
    'run', '--operation', 'incident_map'], { encoding: 'utf8' });
  assert.equal(result.status, 2);
  assert.equal(result.stdout, '');
  assert.match(result.stderr, /--meta/);
});
