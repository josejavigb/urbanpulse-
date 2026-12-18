import test from 'node:test';
import assert from 'node:assert/strict';
import { buildReport, crossProblems } from './spike-report.mjs';
import { SPIKE_PHASES } from './spike-execution.mjs';

const meta = (condition, repetition, overrides = {}) => Object.assign({
  experiment: 'exp3-spike', condition, repetition: String(repetition), git: { sha: 'abc', dirty: false },
  dataset: { fingerprint: 'd1' }, kitVersion: '1.0.0', sloVersion: 's', parameters: { accounts: 'volume' },
  backend: { profiles: 'dev,perf', springApplicationJson: null }, machine: { id: 'm1' },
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
