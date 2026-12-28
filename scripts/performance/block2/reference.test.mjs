import { test } from 'node:test';
import assert from 'node:assert/strict';
import { verifyMetadata, verifyCompose, protectedChanges, BASE_SHA, DATASET_FINGERPRINT } from './reference.mjs';

test('regression: Exp4 analysis helpers do not masquerade as dataset generator changes', () => {
  assert.deepEqual(protectedChanges(['scripts/volume-data/README.md', 'scripts/volume-data/explain.mjs',
    'scripts/volume-data/lib/query-indexes.mjs', 'scripts/volume-data/lib/query-indexes.test.mjs']), []);
  assert.deepEqual(protectedChanges(['scripts/volume-data/volume.mjs', 'scripts/volume-data/lib/template.mjs',
    'scripts/volume-data/sql/20-incidents.sql', 'scripts/volume-data/unexpected.mjs']),
    ['scripts/volume-data/volume.mjs', 'scripts/volume-data/lib/template.mjs', 'scripts/volume-data/sql/20-incidents.sql', 'scripts/volume-data/unexpected.mjs']);
});

function pair() {
  const baseline = { git: { sha: BASE_SHA, dirty: false }, kitVersion: '1.0.0',
    dataset: { fingerprint: DATASET_FINGERPRINT, size: 10000, seed: 42, scriptVersion: '2', referenceDate: '2026-11-01',
      flywayVersion: 'fixture', tableCounts: { incidents: 10000 } },
    backend: { profiles: 'dev,perf', springApplicationJson: null }, sloVersion: '2026-12-08', machine: { id: 'fixture' },
    versions: { java: '17', postgres: '16', k6: '1.2.2' },
    containers: Object.fromEntries(['urbanpulse-backend', 'urbanpulse-db'].map(name => [name, { cpus: 2, memoryBytes: 2147483648, image: name }])) };
  const candidate = structuredClone(baseline);
  candidate.git = { sha: 'a'.repeat(40), dirty: false, tag: 'v0.2.1' }; candidate.kitVersion = '1.1.0';
  return [baseline, candidate];
}
test('reference allows a script/version change but preserves recorded application and dataset fields', () => {
  assert.equal(verifyMetadata(...pair()).metadataIdentity, true);
});
test('reference rejects missing evidence, drift and resource changes without leaking values', () => {
  for (const mutate of [m => m.dataset.fingerprint = 'different', m => m.dataset.scriptVersion = '3',
    m => m.backend.springApplicationJson = 'private-test-value', m => delete m.versions.java,
    m => m.containers['urbanpulse-db'].cpus = 1, m => m.git.dirty = true]) {
    const [baseline, candidate] = pair(); mutate(candidate);
    assert.throws(() => verifyMetadata(baseline, candidate), error => !error.message.includes('private-test-value'));
  }
});
test('effective Compose compares environment without printing secrets, tolerating worktree paths only', () => {
  const original = { services: { backend: { environment: { JWT_SECRET: 'private-test-value' }, build: { context: '/old' } }, postgres: { environment: { POSTGRES_DB: 'bench' } } } };
  const changed = structuredClone(original); changed.services.backend.build.context = '/new';
  assert.equal(verifyCompose(original, changed).effectiveComposeIdentity, true);
  changed.services.backend.environment.JWT_SECRET = 'different-private-test-value';
  assert.throws(() => verifyCompose(original, changed), error => !error.message.includes('private-test-value'));
});
