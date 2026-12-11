import { test } from 'node:test';
import assert from 'node:assert/strict';
import { comparabilityProblems, compareP95, completed, extract, renderMarkdown, summarize, summarizeCondition } from './report.mjs';

function summary(op, { p50, p95, p99, count = 1200, failed = 0, checkFails = 0, ok = true }) {
  const key = name => `${name}{operation:${op},phase:measure}`;
  return { metrics: {
    [key('http_req_duration')]: { values: { med: p50, 'p(95)': p95, 'p(99)': p99, count }, thresholds: { 'p(95)<500': { ok } } },
    [key('http_req_failed')]: { values: { rate: failed }, thresholds: { 'rate==0': { ok: true } } },
    [key('checks')]: { values: { rate: 1, fails: checkFails }, thresholds: { 'rate==1': { ok: true } } },
  } };
}

const rep = (n, summaries, operations = ['staff_inbox']) => ({
  name: `2026120${n}T000000Z-r${n}`,
  meta: { repetition: n, endedAt: '2026-12-09T00:30:00.000Z', parameters: { measure: '2m', operations }, git: { sha: 'abc', tag: 'v0.2.0', dirty: false },
    dataset: { size: 10000, fingerprint: 'f00d' }, kitVersion: '1.0.0', sloVersion: '2026-12-08', versions: { k6: 'k6 v1.2.2' },
    machine: { id: 'm1', cpus: 8, memoryBytes: 2 ** 34 }, backend: { profiles: 'dev,perf' }, experiment: 'exp1-baseline', condition: 'base' },
  summaries,
});

test('extrae p50, p95, p99, errores, fallos funcionales y el veredicto del SLO', () => {
  const data = extract(summary('staff_inbox', { p50: 10, p95: 40, p99: 80, checkFails: 2, ok: false }), 'staff_inbox');
  assert.deepEqual(data, { p50: 10, p95: 40, p99: 80, count: 1200, errorRate: 0, functionalFailures: 2, missing: [], sloOk: false });
  assert.equal(extract({ metrics: {} }, 'staff_inbox'), null);
});

test('tres repeticiones: mediana, mínimo y máximo, y el SLO de cada una (criterio 5)', () => {
  const reps = [
    rep(1, { staff_inbox: summary('staff_inbox', { p50: 10, p95: 40, p99: 80 }) }),
    rep(2, { staff_inbox: summary('staff_inbox', { p50: 12, p95: 60, p99: 90, ok: false }) }),
    rep(3, { staff_inbox: summary('staff_inbox', { p50: 11, p95: 50, p99: 100 }) }),
  ];
  const [row] = summarizeCondition(reps, 3);
  assert.equal(row.verifiable, true);
  assert.deepEqual(row.p95, { median: 50, min: 40, max: 60 });
  assert.equal(row.p50.median, 11);
  assert.equal(row.rps, 10);
  assert.deepEqual(row.sloByRepetition, ['cumple', 'no cumple', 'cumple']);
  const md = renderMarkdown({ condition: 'base', reps, rows: [row] });
  assert.match(md, /\| `staff_inbox` \| 200 \/ 500 \/ 1000 \| 11\.0 \[10\.0–12\.0\] \| 50\.0 \[40\.0–60\.0\] \|/);
  assert.match(md, /cumple, no cumple, cumple/);
  assert.match(md, /v0\.2\.0/);
});

test('si falta una repetición, la operación sale no verificable', () => {
  const reps = [rep(1, { staff_inbox: summary('staff_inbox', { p50: 10, p95: 40, p99: 80 }) }), rep(2, {})];
  const [row] = summarizeCondition(reps, 3);
  assert.equal(row.verifiable, false);
  assert.deepEqual(row.sloByRepetition, ['cumple', 'falta']);
  assert.match(renderMarkdown({ condition: 'base', reps, rows: [row] }), /`staff_inbox` \(no verificable\)/);
});

test('repeticiones de distinto código o datos no se juntan', () => {
  const a = rep(1, {}); const b = rep(2, {});
  b.meta.dataset = { size: 10000, fingerprint: 'beef' };
  assert.match(renderMarkdown({ condition: 'base', reps: [a, b], rows: [] }), /no se pueden juntar.*datos distinto/);
});

test('RQ-06: la diferencia de p95 dentro y fuera del rango entre repeticiones', () => {
  const row = (median, min, max) => summarize('staff_inbox', [1, 2, 3].map(() => ({ data: null })), 0) && {
    operation: 'staff_inbox', verifiable: true, p95: { median, min, max } };
  assert.equal(compareP95(row(50, 40, 60), row(55, 50, 58)).verdict, 'dentro del rango');
  assert.equal(compareP95(row(50, 48, 52), row(70, 69, 71)).verdict, 'fuera del rango');
  assert.equal(compareP95(row(50, 48, 52), Object.assign(row(70, 69, 71), { verifiable: false })).verdict, 'no verificable');
});

test('las repeticiones que no terminaron se descartan y se nombran', () => {
  const ok = rep(1, { staff_inbox: summary('staff_inbox', { p50: 10, p95: 40, p99: 80 }) });
  const cut = rep(2, {});
  cut.meta.endedAt = null;
  const { done, aborted } = completed([ok, cut, { name: 'sin-meta', meta: null, summaries: {} }]);
  assert.deepEqual(done.map(r => r.name), [ok.name]);
  assert.equal(aborted.length, 2);
  assert.match(renderMarkdown({ condition: 'base', reps: done, rows: [], aborted }), /Descartadas por no terminar: .*-r2, sin-meta/);
});

test('sin la duración de la medida en meta.json, las peticiones por segundo no se suponen', () => {
  const r = rep(1, { staff_inbox: summary('staff_inbox', { p50: 10, p95: 40, p99: 80 }) });
  delete r.meta.parameters.measure;
  const [row] = summarizeCondition([r], 1);
  assert.equal(row.rps, null);
});

// Revisión de Juanjo en #338: repeticiones incompatibles y métricas ausentes

const three = () => [1, 2, 3].map(n => rep(n, { staff_inbox: summary('staff_inbox', { p50: 10, p95: 40 + n, p99: 80 }) }));

test('tres repeticiones con el mismo número no acreditan tres repeticiones', () => {
  const reps = three();
  for (const r of reps) r.meta.repetition = 1;
  assert.match(comparabilityProblems(reps)[0], /números de repetición repetidos/);
  assert.equal(summarizeCondition(reps, 3)[0].verifiable, false);
});

test('código, datos, cuentas o configuración distintos impiden juntar las repeticiones', () => {
  for (const [field, change] of [['código', m => { m.git = { sha: 'otro' }; }], ['datos', m => { m.dataset = { fingerprint: 'beef' }; }],
    ['cuentas', m => { m.parameters.accounts = 'dev'; }], ['configuración del backend', m => { m.backend = { profiles: 'dev,perf', springApplicationJson: '{}' }; }]]) {
    const reps = three();
    change(reps[2].meta);
    assert.ok(comparabilityProblems(reps).some(p => p.startsWith(field)), field);
    assert.equal(summarizeCondition(reps, 3)[0].verifiable, false, field);
  }
  assert.deepEqual(comparabilityProblems(three()), []);
  assert.equal(summarizeCondition(three(), 3)[0].verifiable, true);
});

test('sin la métrica de errores o de checks (o sin sus umbrales), la repetición no cumple ni deja de cumplir: no verificable', () => {
  const reps = three();
  delete reps[0].summaries.staff_inbox.metrics['checks{operation:staff_inbox,phase:measure}'];
  delete reps[1].summaries.staff_inbox.metrics['http_req_failed{operation:staff_inbox,phase:measure}'].thresholds;
  const [row] = summarizeCondition(reps, 3);
  assert.equal(row.verifiable, false);
  assert.equal(row.functionalFailures, null);
  assert.match(row.sloByRepetition[0], /no verificable \(falta checks\)/);
  assert.match(row.sloByRepetition[1], /no verificable \(falta http_req_failed\)/);
  assert.equal(row.sloByRepetition[2], 'cumple');
});
