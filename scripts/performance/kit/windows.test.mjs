import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { computeWindows, percentile, readPoints } from './windows.mjs';

const FIXTURE = new URL('./fixtures/smoke-staff_inbox.samples.json.gz', import.meta.url).pathname;
const SUMMARY = JSON.parse(readFileSync(new URL('./fixtures/smoke-staff_inbox.summary.json', import.meta.url), 'utf8'));

test('percentil con interpolación lineal entre rangos, como k6', () => {
  const values = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10];
  const near = (a, b) => assert.ok(Math.abs(a - b) < 1e-9, `${a} ≠ ${b}`);
  near(percentile(values, 0.5), 5.5);
  near(percentile(values, 0.95), 9.55);
  near(percentile(values, 0.99), 9.91);
  assert.equal(percentile([7], 0.95), 7);
  assert.equal(percentile([], 0.5), null);
});

function synthetic({ count, start = 0, every = 100, phase = 'measure', failEvery = 0 }) {
  const points = [];
  for (let i = 0; i < count; i++) {
    const tags = { operation: 'staff_inbox', phase, scenario: `staff_inbox_${phase}` };
    points.push({ metric: 'http_req_duration', time: start + i * every, value: i + 1, tags });
    points.push({ metric: 'http_req_failed', time: start + i * every, value: failEvery && i % failEvery === 0 ? 1 : 0, tags });
    points.push({ metric: 'iterations', time: start + i * every, value: 1, tags: { scenario: `staff_inbox_${phase}`, phase } });
  }
  return points;
}

test('ventanas de 10 s con sus muestras, percentiles, ritmo y errores', () => {
  // 200 peticiones, una cada 100 ms: dos ventanas de 100
  const windows = computeWindows(synthetic({ count: 200, failEvery: 50 }));
  assert.equal(windows.length, 2);
  const [first, second] = windows;
  assert.equal(first.metrics.samples, 100);
  assert.equal(first.metrics.p50Ms, 50.5);
  assert.equal(first.metrics.p95Ms, 95.05);
  assert.equal(first.metrics.throughputRps, 10);
  assert.equal(first.metrics.errorRate, 0.02);
  assert.equal(first.startSeconds, 0);
  assert.equal(first.endSeconds, 10);
  assert.equal(second.metrics.p50Ms, 150.5);
  assert.equal(second.startMs, 10000);
});

test('menos de 100 muestras: la ventana sale no verificable (criterio 4)', () => {
  const windows = computeWindows(synthetic({ count: 50, every: 200 }));
  assert.equal(windows.length, 1);
  assert.equal(windows[0].metrics.samples, 50);
  assert.equal(windows[0].verifiable, false);
  assert.equal(computeWindows(synthetic({ count: 50, every: 200 }), { minSamples: 10 })[0].verifiable, true);
});

test('dropped_iterations se atribuye a la operación de su escenario y da la tasa de descartes', () => {
  const points = synthetic({ count: 100 });
  points.push({ metric: 'dropped_iterations', time: 500, value: 25, tags: { scenario: 'staff_inbox_measure', phase: 'measure' } });
  const [w] = computeWindows(points);
  assert.equal(w.metrics.droppedIterations, 25);
  assert.equal(w.metrics.dropRate, 0.2);
});

test('la preparación no cuenta y cada fase va por separado', () => {
  const points = [...synthetic({ count: 100, phase: 'warmup' }), ...synthetic({ count: 100, start: 30000 })];
  points.push({ metric: 'http_req_duration', time: 0, value: 9999, tags: { operation: 'setup' } });
  const windows = computeWindows(points);
  assert.deepEqual(windows.map(w => w.phase), ['measure', 'warmup']);
  assert.equal(windows.find(w => w.phase === 'measure').stable, true);
  assert.equal(windows.find(w => w.phase === 'warmup').stable, false);
  assert.ok(windows.every(w => w.metrics.p99Ms < 9999));
});

test('con las muestras reales de un humo, los percentiles de la fase coinciden con los de k6 (±1 ms)', async () => {
  const windows = computeWindows(await readPoints(FIXTURE), { windowSeconds: 3600, minSamples: 1 });
  const measure = windows.filter(w => w.operation === 'staff_inbox' && w.phase === 'measure');
  assert.equal(measure.length, 1);
  const k6 = SUMMARY.metrics['http_req_duration{operation:staff_inbox,phase:measure}'].values;
  assert.equal(measure[0].metrics.samples, k6.count);
  assert.ok(Math.abs(measure[0].metrics.p50Ms - k6.med) <= 1);
  assert.ok(Math.abs(measure[0].metrics.p95Ms - k6['p(95)']) <= 1);
  assert.ok(Math.abs(measure[0].metrics.p99Ms - k6['p(99)']) <= 1);
});

test('los campos que consume el adaptador de Juanjo (block2/ANALYSIS.md)', () => {
  const [w] = computeWindows(synthetic({ count: 100 }));
  for (const field of ['operation', 'loadUnit', 'load', 'stable', 'startSeconds', 'endSeconds', 'startMs', 'endMs', 'metrics']) {
    assert.ok(field in w, `falta ${field}`);
  }
  for (const field of ['samples', 'p50Ms', 'p95Ms', 'p99Ms', 'throughputRps', 'errorRate', 'droppedIterations', 'dropRate']) {
    assert.ok(field in w.metrics, `falta metrics.${field}`);
  }
});

test('con 300.000 muestras no revienta y reparte bien las ventanas (experimentos 2 y 3)', () => {
  const points = synthetic({ count: 300000, every: 1 });
  const windows = computeWindows(points);
  assert.equal(windows.length, 30);
  assert.equal(windows[0].metrics.samples, 10000);
  assert.equal(windows.reduce((s, w) => s + w.metrics.samples, 0), 300000);
});

// Revisión de Juanjo en #338: niveles de carga, descartes sin respuestas y fuera del rango de las duraciones

function level({ load, start, count = 100, scenario = `incident_map_l${load}` }) {
  const tags = { operation: 'incident_map', phase: 'measure', scenario, load: String(load), load_unit: 'vus', stable: 'true' };
  const pts = [];
  for (let i = 0; i < count; i++) {
    pts.push({ metric: 'http_req_duration', time: start + i * 100, value: load + i / 100, tags });
    pts.push({ metric: 'http_req_failed', time: start + i * 100, value: 0, tags });
  }
  return pts;
}

test('dos niveles de carga de la misma operación y fase no se mezclan', () => {
  const windows = computeWindows([...level({ load: 1, start: 0 }), ...level({ load: 20, start: 10000 })]);
  assert.deepEqual(windows.map(w => [w.load, w.scenario, w.metrics.samples]), [[1, 'incident_map_l1', 100], [20, 'incident_map_l20', 100]]);
  assert.ok(windows.every(w => w.loadUnit === 'vus' && w.stable === true));
});

test('un escenario saturado que solo tiene dropped_iterations conserva sus descartes, sin latencias', () => {
  const tags = { scenario: 'incident_map_l50', phase: 'measure', operation: 'incident_map', load: '50', load_unit: 'iterations/s' };
  const [w] = computeWindows([{ metric: 'dropped_iterations', time: 0, value: 25, tags }]);
  assert.equal(w.operation, 'incident_map');
  assert.equal(w.metrics.droppedIterations, 25);
  assert.equal(w.metrics.samples, 0);
  assert.equal(w.metrics.p95Ms, null);
  assert.equal(w.verifiable, false);
});

test('los descartes fuera del rango de las duraciones del mismo escenario no se pierden', () => {
  const pts = synthetic({ count: 100 });
  pts.push({ metric: 'dropped_iterations', time: 10500, value: 25, tags: { scenario: 'staff_inbox_measure', phase: 'measure' } });
  pts.push({ metric: 'dropped_iterations', time: -2000, value: 5, tags: { scenario: 'staff_inbox_measure', phase: 'measure' } });
  const windows = computeWindows(pts);
  assert.equal(windows.reduce((s, w) => s + w.metrics.droppedIterations, 0), 30);
  assert.equal(windows[0].metrics.droppedIterations, 5);
});

test('la última ventana, más corta que 10 s, no se da por completa', () => {
  const windows = computeWindows(synthetic({ count: 150 }));
  assert.equal(windows[0].complete, true);
  assert.equal(windows[1].complete, false);
});
