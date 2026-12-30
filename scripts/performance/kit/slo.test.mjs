import { test } from 'node:test';
import assert from 'node:assert/strict';
import { LATENCY_SLO, OPERATIONS, SLO_VERSION, sloFor, submetric, thresholdsFor, VOLUME_OPERATIONS } from './slo.mjs';

const thresholdsOf = (all, key) => all[key].map(t => t.threshold);

test('el mapa tiene sus propios SLO sobre la fase de medida (criterio 1)', () => {
  const all = thresholdsFor(['incident_map']);
  assert.deepEqual(thresholdsOf(all, 'http_req_duration{operation:incident_map,phase:measure}'),
    ['p(50)<300', 'p(95)<800', 'p(99)<1500']);
  assert.deepEqual(thresholdsOf(all, 'http_req_failed{operation:incident_map,phase:measure}'), ['rate==0']);
  assert.deepEqual(thresholdsOf(all, 'checks{operation:incident_map,phase:measure}'), ['rate==1']);
});

test('cada grupo de 7.2 del DD-007', () => {
  const p95 = op => thresholdsOf(thresholdsFor([op]), submetric('http_req_duration', op))[1];
  assert.equal(p95('staff_inbox'), 'p(95)<500');
  assert.equal(p95('create_incident'), 'p(95)<800');
  assert.equal(p95('login'), 'p(95)<800');
  assert.equal(thresholdsOf(thresholdsFor(['login']), submetric('http_req_duration', 'login'))[0], 'p(50)<400');
});

test('las ocho operaciones del DD-007 tienen grupo', () => {
  assert.deepEqual(Object.keys(OPERATIONS).sort(), ['create_incident', 'incident_detail', 'incident_map', 'login',
    'my_incidents', 'notifications', 'staff_inbox', 'validate_incident']);
  for (const op of Object.keys(OPERATIONS)) assert.ok(sloFor(op).latency.p99 > 0);
});

test('ningún umbral aborta la prueba', () => {
  const all = thresholdsFor(Object.keys(OPERATIONS));
  for (const list of Object.values(all)) for (const t of list) assert.equal(t.abortOnFail, false);
});

test('fuera de la línea base se admite menos de un 1 % de errores y los fallos funcionales solo se informan', () => {
  const all = thresholdsFor(['staff_inbox'], { baseline: false });
  assert.deepEqual(thresholdsOf(all, 'http_req_failed{operation:staff_inbox,phase:measure}'), ['rate<0.01']);
  assert.deepEqual(thresholdsOf(all, 'checks{operation:staff_inbox,phase:measure}'), ['rate>=0']);
});

test('una operación desconocida no tiene SLO', () => {
  assert.throws(() => thresholdsFor(['create']), /Operación sin SLO: create/);
});

test('la versión de los SLO es una fecha', () => {
  assert.match(SLO_VERSION, /^\d{4}-\d{2}-\d{2}$/);
});

test('las variantes del experimento 4 tienen el SLO de su grupo y no entran entre las ocho del DD-007', () => {
  assert.equal(sloFor('inbox_department').group, 'read');
  assert.equal(sloFor('map_city').latency.p95, LATENCY_SLO.map.p95);
  assert.equal(sloFor('attachments_cursor').group, 'read');
  for (const name of Object.keys(VOLUME_OPERATIONS)) assert.ok(!(name in OPERATIONS));
  assert.equal(Object.keys(thresholdsFor(Object.keys(VOLUME_OPERATIONS))).length, Object.keys(VOLUME_OPERATIONS).length * 3);
});
