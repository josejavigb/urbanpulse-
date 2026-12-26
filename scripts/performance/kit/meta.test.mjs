import { test } from 'node:test';
import assert from 'node:assert/strict';
import { buildMeta, datasetFrom, finishMeta, machineId } from './meta.mjs';
import { SLO_VERSION } from './slo.mjs';
import { KIT_VERSION } from './version.mjs';

const ROW = { id: 1, seed: 42, size: 10000, reference_date: '2026-11-01', script_version: '2', flyway_version: '202612072000',
  generated_at: '2026-12-08T23:58:00Z', verified_at: '2026-12-08T23:58:20Z', fingerprint: 'abc123', table_counts: { incidents: 10000 } };

function sample(overrides = {}) {
  return Object.assign({
    run: { experiment: 'exp1-baseline', condition: 'base', repetition: '2', runId: '20261209T000000Z-r2' },
    git: { sha: 'deadbeef', describe: 'v0.2.0', tag: 'v0.2.0', dirty: false },
    dataset: datasetFrom(ROW, 'urbanpulse_bench'),
    versions: { k6: 'k6 v1.2.2', java: 'openjdk 17', postgres: '16.16', docker: '29.1' },
    machine: { id: machineId('host', 'cpu'), os: 'Linux 6', arch: 'x64', cpuModel: 'cpu', cpus: 8, memoryBytes: 16e9 },
    containers: { 'urbanpulse-backend': { cpus: 'sin límite', memoryBytes: 'sin límite', image: 'backend' } },
    backend: { profiles: 'dev,perf', springApplicationJson: null },
    parameters: { vus: 10, warmup: '30s', measure: '2m', pacingSeconds: 1, size: 10000, operations: ['staff_inbox'], accounts: 'volume' },
    startedAt: new Date('2026-12-09T01:00:00+01:00'),
  }, overrides);
}

test('meta.json tiene todos los campos de la decisión 8 (criterio 6)', () => {
  const meta = buildMeta(sample());
  for (const field of ['kitVersion', 'sloVersion', 'runId', 'experiment', 'condition', 'repetition', 'startedAt', 'endedAt',
    'git', 'dataset', 'versions', 'machine', 'containers', 'backend', 'parameters']) {
    assert.ok(field in meta, `falta ${field}`);
  }
  assert.equal(meta.kitVersion, KIT_VERSION);
  assert.equal(meta.sloVersion, SLO_VERSION);
  assert.equal(meta.repetition, 2);
  assert.equal(meta.git.tag, 'v0.2.0');
  assert.equal(meta.dataset.fingerprint, 'abc123');
  assert.equal(meta.dataset.verifiedAt, '2026-12-08T23:58:20Z');
  assert.equal(meta.dataset.template, 'urbanpulse_ref_10000');
  assert.equal(meta.parameters.accounts, 'volume');
});

test('las fechas van en UTC, y finish pone endedAt', () => {
  const meta = buildMeta(sample());
  assert.equal(meta.startedAt, '2026-12-09T00:00:00.000Z');
  assert.equal(meta.endedAt, null);
  assert.equal(finishMeta(meta, new Date('2026-12-09T00:25:00Z')).endedAt, '2026-12-09T00:25:00.000Z');
});

test('sin dataset_info no hay repetición', () => {
  assert.throws(() => buildMeta(sample({ dataset: datasetFrom(null, 'urbanpulse_bench') })), /Falta dataset_info/);
  assert.throws(() => buildMeta(sample({ dataset: { fingerprint: '' } })), /Falta dataset_info/);
});

test('sin experimento, condición, repetición o runId no hay repetición', () => {
  assert.throws(() => buildMeta(sample({ run: { experiment: 'exp1-baseline', condition: 'base', repetition: '1' } })), /Falta runId/);
});

test('la máquina se identifica sin su nombre', () => {
  const id = machineId('portatil-de-nacho', 'Intel');
  assert.match(id, /^[0-9a-f]{12}$/);
  assert.equal(id, machineId('portatil-de-nacho', 'Intel'));
  assert.ok(!JSON.stringify(buildMeta(sample())).includes('portatil'));
});

test('meta.json no lleva tokens ni contraseñas', () => {
  const text = JSON.stringify(buildMeta(sample()));
  assert.ok(!/eyJ[\w-]+\./.test(text));
  assert.ok(!text.includes('urbanpulse-dev'));
});

test('la versión del kit con el experimento 4 es la 1.1.0', () => {
  assert.equal(KIT_VERSION, '1.1.0');
});

test('meta.json anota lo que la condición cambió en la base, y sin cambios no añade el campo', () => {
  const changes = { droppedIndexes: ['a_idx'], seededC5: { incidentId: 7, attachments: 2020, comments: 2020 } };
  assert.deepEqual(buildMeta(sample({ databaseChanges: changes })).databaseChanges, changes);
  assert.ok(!('databaseChanges' in buildMeta(sample())));
});
