import { test } from 'node:test';
import assert from 'node:assert/strict';
import { MAX_TEST_SECONDS, PHASE_GAP_SECONDS, SYSTEM_TAGS, buildOptions, consoleSummary, phased, publicSummary, seconds, testSeconds } from './scenarios.mjs';

test('duraciones', () => {
  assert.equal(seconds('30s'), 30);
  assert.equal(seconds('2m'), 120);
  assert.equal(seconds('1m30s'), 90);
  assert.equal(seconds(10), 10);
  assert.equal(seconds('1h'), 3600);
  assert.throws(() => seconds('2d'), /Duración no válida/);
});

test('la medida empieza cuando acaba el calentamiento, cada una con su fase', () => {
  const s = phased('staff_inbox', { vus: 10, exec: 'run', tags: { experiment: 'exp1-baseline', condition: 'base', repetition: '1' } });
  assert.deepEqual(Object.keys(s), ['staff_inbox_warmup', 'staff_inbox_measure']);
  assert.equal(s.staff_inbox_warmup.startTime, '0s');
  assert.equal(s.staff_inbox_warmup.duration, '30s');
  assert.equal(s.staff_inbox_measure.startTime, `${30 + PHASE_GAP_SECONDS}s`);
  assert.equal(s.staff_inbox_measure.duration, '120s');
  assert.equal(s.staff_inbox_measure.executor, 'constant-vus');
  assert.equal(s.staff_inbox_measure.vus, 10);
  assert.deepEqual(s.staff_inbox_measure.tags, { experiment: 'exp1-baseline', condition: 'base', repetition: '1', phase: 'measure' });
  assert.equal(s.staff_inbox_warmup.tags.phase, 'warmup');
});

test('sin calentamiento, solo la medida', () => {
  const s = phased('login', { vus: 1, warmup: 0, measure: '10s', exec: 'run' });
  assert.deepEqual(Object.keys(s), ['login_measure']);
  assert.equal(s.login_measure.startTime, '0s');
});

test('opciones: umbrales, estadísticas del resumen y etiquetas de sistema sin url', () => {
  const o = buildOptions({ scenarios: {}, operations: ['staff_inbox'] });
  assert.ok(!o.systemTags.includes('url'));
  for (const t of ['name', 'status', 'method', 'scenario', 'check', 'expected_response']) assert.ok(o.systemTags.includes(t));
  assert.deepEqual(o.summaryTrendStats, ['med', 'p(95)', 'p(99)', 'avg', 'min', 'max', 'count']);
  assert.ok(o.thresholds['http_req_duration{operation:staff_inbox,phase:measure}']);
  assert.ok(!SYSTEM_TAGS.includes('vu') && !SYSTEM_TAGS.includes('iter'));
});

test('summary.json no lleva setup_data ni nada con forma de token', () => {
  const token = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abcdefghijklmnop';
  const text = publicSummary({ metrics: {}, setup_data: { tokens: { citizen: [token] } } });
  assert.ok(!text.includes('setup_data'));
  assert.throws(() => publicSummary({ metrics: {}, other: token }), /forma de token/);
});

test('resumen de consola por operación medida', () => {
  const text = consoleSummary({ metrics: {
    'http_req_duration{operation:staff_inbox,phase:measure}': { values: { med: 12.34, 'p(95)': 40, 'p(99)': 80, count: 1200 } },
    'checks{operation:staff_inbox,phase:measure}': { values: { rate: 1 } },
    'http_req_failed{operation:staff_inbox,phase:measure}': { values: { rate: 0 } },
    'http_req_duration{operation:staff_inbox,phase:warmup}': { values: { med: 99 } },
  } });
  assert.match(text, /staff_inbox: p50 12\.3 ms · p95 40\.0 ms · p99 80\.0 ms · 1200 peticiones · errores 0\.00 % · checks 100\.00 %/);
  assert.ok(!text.includes('99.0'));
});

test('una ejecución de más de 50 minutos se rechaza: los tokens caducan a la hora (decisión 4)', () => {
  const exp1 = phased('staff_inbox', { vus: 10, exec: 'run' });
  assert.equal(testSeconds(exp1), 30 + PHASE_GAP_SECONDS + 120 + PHASE_GAP_SECONDS);
  assert.ok(buildOptions({ scenarios: exp1, operations: ['staff_inbox'] }));
  const long = phased('staff_inbox', { vus: 10, measure: '55m', exec: 'run' });
  assert.ok(testSeconds(long) > MAX_TEST_SECONDS);
  assert.throws(() => buildOptions({ scenarios: long, operations: ['staff_inbox'] }), /tokens caducan a la hora/);
});

test('las rampas cuentan la suma de sus stages: una de 60 minutos se rechaza (revisión de Juanjo en #338)', () => {
  const ramp = { capacity: { executor: 'ramping-vus', startTime: '0s', stages: [{ duration: '60m', target: 10 }], gracefulStop: '2s' } };
  assert.ok(testSeconds(ramp) >= 3600);
  assert.throws(() => buildOptions({ scenarios: ramp, operations: ['incident_map'] }), /tokens caducan a la hora/);
  const arrival = { spike: { executor: 'ramping-arrival-rate', startTime: '5m', stages: [{ duration: '20m', target: 50 }, { duration: '30m', target: 0 }] } };
  assert.equal(testSeconds(arrival), 300 + 50 * 60 + 30);
  assert.throws(() => buildOptions({ scenarios: arrival, operations: ['incident_map'] }), /tokens caducan/);
  const ok = { ramp: { executor: 'ramping-vus', stages: [{ duration: '10m', target: 50 }, { duration: '10m', target: 0 }] } };
  assert.ok(buildOptions({ scenarios: ok, operations: ['incident_map'] }));
});
