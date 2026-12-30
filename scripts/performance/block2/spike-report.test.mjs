import test from 'node:test';
import assert from 'node:assert/strict';
import { buildReport, crossProblems, metaProblems } from './spike-report.mjs';
import { SPIKE_PHASES } from './spike-execution.mjs';

const SHA = 'a'.repeat(40);
const FINGERPRINT = 'b'.repeat(64);
const meta = (condition, repetition, overrides = {}) => Object.assign({
  schema: 1, experiment: 'exp3-spike', condition, repetition, runId: `20261220T10000${repetition}Z-r${repetition}-${condition}`,
  startedAt: '2026-12-20T10:00:00Z', endedAt: '2026-12-20T10:10:00Z',
  git: { sha: SHA, dirty: false }, dataset: { fingerprint: FINGERPRINT, verifiedAt: '2026-12-20T09:00:00Z' },
  kitVersion: '1.0.0', sloVersion: 's', versions: { k6: '1', java: '17', postgres: '16' }, containers: {},
  parameters: { accounts: 'volume', profile: {}, analysis: {} },
  backend: { profiles: 'dev,perf', springApplicationJson: null }, machine: { id: 'm1', cpus: 8, memoryBytes: 16e9 },
}, overrides);

const stats = p95 => ({ samples: 900, p50Ms: p95 / 2, p95Ms: p95, p99Ms: p95 * 1.5, throughputRps: 12, errorRate: 0,
  droppedIterations: 0 });
const analysis = spikeP95 => ({
  byPhase: Object.fromEntries(['create', 'map'].map(op => [op, Object.fromEntries(SPIKE_PHASES.map(phase =>
    [phase, stats(phase === 'spike' ? spikeP95 : 100)]))])),
  recovery: { http: { status: 'observed', fromPeakEndSeconds: 70 }, full: { status: 'notVerifiable' } },
  sloReturn: { status: 'neverBroken' },
});
const runs = (condition, p95s) => p95s.map((p95, i) => ({ meta: meta(condition, i + 1), analysis: analysis(p95) }));

test('da la mediana con el mínimo y el máximo de cada fase y condición', () => {
  const { text, problems } = buildReport({ control: runs('control', [300, 200, 400]), mixed: runs('mixed', [500, 700, 600]) });
  assert.deepEqual(problems, []);
  assert.match(text, /\| spike \| control \| 150 ms \[100 ms–200 ms\] \| 300 ms \[200 ms–400 ms\]/);
  assert.match(text, /\| spike \| mixed \| 300 ms \[250 ms–350 ms\] \| 600 ms \[500 ms–700 ms\]/);
  assert.match(text, /\| control \| 1 \| no se incumplen \| 70 s tras el pico \| no verificable con k6/);
});

test('con menos de tres repeticiones no da tabla', () => {
  const { text, problems } = buildReport({ control: runs('control', [300, 200]), mixed: runs('mixed', [500, 700, 600]) });
  assert.deepEqual(problems, ['control: 2 repeticiones de 3']);
  assert.match(text, /No comparable/);
  assert.doesNotMatch(text, /\| spike \|/);
});

test('control y mixto tienen que medirse con el mismo código, datos y máquina', () => {
  const mixed = runs('mixed', [500, 700, 600]).map(r => Object.assign(r, { meta: meta('mixed', r.meta.repetition, { machine: { id: 'm2' } }) }));
  assert.deepEqual(crossProblems(runs('control', [1, 2, 3]), mixed), ['máquina distinto entre control y mixto']);
});

test('un valor que falta en una repetición sale no verificable, nunca 0', () => {
  const control = runs('control', [300, 200, 400]);
  control[1].analysis.byPhase.create.spike.p95Ms = null;
  const { text } = buildReport({ control, mixed: runs('mixed', [500, 700, 600]) });
  assert.match(text, /\| spike \| control \| [^|]+\| no verificable \|/);
});

test('una repetición sin terminar, sin SHA o sin datos verificados no cuenta, aunque las demás también lo omitan', () => {
  const strip = (r, patch) => Object.assign(r, { meta: Object.assign({}, r.meta, patch) });
  const control = runs('control', [300, 200, 400]).map(r => strip(r, { git: undefined }));
  const { text, problems } = buildReport({ control, mixed: runs('mixed', [500, 700, 600]) });
  assert.match(text, /No comparable/);
  assert.ok(problems.some(p => /control, .*git\.sha/.test(p)));

  const unfinished = runs('control', [300, 200, 400]);
  strip(unfinished[2], { endedAt: null });
  assert.ok(buildReport({ control: unfinished, mixed: runs('mixed', [5, 7, 6]) }).problems
    .some(p => /endedAt \(repetición sin terminar\)/.test(p)));
});

test('el mismo runId o el mismo número de repetición no pueden contar dos veces', () => {
  const control = runs('control', [300, 200, 400]);
  control[1].meta = Object.assign({}, control[1].meta, { runId: control[0].meta.runId, repetition: 1 });
  const { problems } = buildReport({ control, mixed: runs('mixed', [500, 700, 600]) });
  assert.ok(problems.includes('control: número de repetición repetido'));
  assert.ok(problems.includes('runId repetido: la misma repetición no puede contar dos veces'));
});

test('metaProblems acepta un meta completo', () => {
  assert.deepEqual(metaProblems(meta('control', 1)), []);
});
