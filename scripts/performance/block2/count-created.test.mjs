import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { gzipSync } from 'node:zlib';
import { countCreated } from './count-created.mjs';

const point = (status, phase = 'measure', operation = 'create_incident', value = 1) =>
  ({ type: 'Point', metric: 'http_reqs', data: { value, tags: { status, phase, operation } } });
test('growth counts every phase once, excludes other operations and records zero without failure', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'capacity-growth-'));
  try {
    const file = join(dir, 'samples.gz');
    const rows = [point('201', 'warmup'), point('201', 'ramp'), point('201'), point('400'), point('201', 'measure', 'incident_map')];
    writeFileSync(file, gzipSync(rows.map(JSON.stringify).join('\n')));
    assert.equal(await countCreated(file), 3);
    writeFileSync(file, gzipSync(JSON.stringify(point('400'))));
    assert.equal(await countCreated(file), 0);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
test('growth fails closed for invalid gzip, JSON, counters, empty evidence and missing files', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'capacity-growth-'));
  try {
    const file = join(dir, 'samples.gz');
    for (const body of [Buffer.from('bad gzip'), gzipSync('bad json'), gzipSync(''), gzipSync(JSON.stringify(point('201', 'measure', 'create_incident', 2)))]) {
      writeFileSync(file, body);
      await assert.rejects(() => countCreated(file));
    }
    await assert.rejects(() => countCreated(join(dir, 'missing')));
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
