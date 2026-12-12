import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { gzipSync } from 'node:zlib';
import { checkFile, pointProblems, textProblems } from './privacy.mjs';

const fixture = name => new URL(`./fixtures/${name}`, import.meta.url).pathname;
const point = tags => ({ metric: 'http_req_duration', type: 'Point', data: { time: '2026-12-09T00:00:00Z', value: 1, tags } });

test('las muestras y el resumen de un humo real no llevan url, ids ni tokens (criterio 3)', async () => {
  assert.deepEqual(await checkFile(fixture('smoke-staff_inbox.samples.json.gz')), []);
  assert.deepEqual(await checkFile(fixture('smoke-staff_inbox.summary.json')), []);
});

test('una muestra con la etiqueta url falla', () => {
  assert.match(pointProblems(point({ url: 'http://backend:8080/api/v1/incidents/42' }))[0], /etiqueta url/);
});

test('name con un id falla; con la plantilla, no', () => {
  assert.match(pointProblems(point({ name: '/api/v1/incidents/42' }))[0], /name lleva un id/);
  assert.match(pointProblems(point({ name: '/api/v1/incidents/42:validate' }))[0], /name lleva un id/);
  assert.deepEqual(pointProblems(point({ name: '/api/v1/incidents/{id}:validate' })), []);
  assert.deepEqual(pointProblems(point({ name: '/api/v1/auth/login' })), []);
});

test('algo con forma de JWT falla', () => {
  assert.equal(textProblems('{"token":"eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abcdefghijk"}').length, 1);
  assert.deepEqual(textProblems('{"ok":true}'), []);
});

test('un samples.json.gz con un token o con url falla al comprobar el fichero', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'k6-privacy-'));
  const file = join(dir, 'samples.json.gz');
  const lines = [point({ name: '/api/v1/notifications' }), point({ url: 'http://x/api/v1/incidents/7', name: '/api/v1/incidents/7' })];
  writeFileSync(file, gzipSync(lines.map(l => JSON.stringify(l)).join('\n') + '\neyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abcdefghijk\n'));
  const problems = await checkFile(file);
  assert.ok(problems.some(p => /etiqueta url/.test(p)));
  assert.ok(problems.some(p => /name lleva un id/.test(p)));
  assert.ok(problems.some(p => /forma de token/.test(p)));
});
