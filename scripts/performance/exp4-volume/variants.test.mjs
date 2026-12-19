import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { OPERATIONS, sloFor, VOLUME_OPERATIONS } from '../kit/slo.mjs';
import {
  addDays, CENTER_BOX, CITY_BOX, FILTER_PRIORITY, inboxParams, MAP_LIMIT, mineFilters, mineParams, WINDOW_DAYS,
} from './variants.mjs';

const CONFIG = JSON.parse(readFileSync(new URL('./operations.json', import.meta.url), 'utf8'));
const SCRIPT = readFileSync(new URL('./volume.js', import.meta.url), 'utf8');

test('addDays suma días a una fecha y rechaza lo que no es una fecha', () => {
  assert.equal(addDays('2026-11-01', -30), '2026-10-02');
  assert.equal(addDays('2026-03-01', -1), '2026-02-28');
  assert.throws(() => addDays('hoy', -1), /Fecha no válida/);
  assert.throws(() => addDays(undefined, -1), /Fecha no válida/);
});

test('C1: cuatro variantes con los parámetros de explain.mjs', () => {
  assert.deepEqual(inboxParams('inbox_default'), {});
  assert.deepEqual(inboxParams('inbox_filtered', { categoryId: '3', referenceDate: '2026-11-01' }),
    { categoryId: '3', priority: FILTER_PRIORITY, createdFrom: addDays('2026-11-01', -WINDOW_DAYS), createdTo: '2026-11-01' });
  assert.deepEqual(inboxParams('inbox_cursor', { pageToken: 'abc' }), { pageToken: 'abc' });
  assert.deepEqual(inboxParams('inbox_department', { departmentId: '4' }), { departmentId: '4' });
});

test('C1: sin lo que necesita cada variante, falla con un mensaje que lo dice', () => {
  assert.throws(() => inboxParams('inbox_filtered', { referenceDate: '2026-11-01' }), /CATEGORY_ID/);
  assert.throws(() => inboxParams('inbox_cursor'), /pageToken/);
  assert.throws(() => inboxParams('inbox_department'), /DEPARTMENT_ID/);
  assert.throws(() => inboxParams('otra'), /desconocida/);
});

test('C2: las cajas caben en el máximo del mapa (0,5° por eje) y el centro está dentro de la ciudad', () => {
  for (const box of [CENTER_BOX, CITY_BOX]) {
    assert.ok(box.maxLatitude - box.minLatitude <= 0.5 && box.maxLongitude - box.minLongitude <= 0.5);
  }
  assert.ok(CENTER_BOX.minLatitude >= CITY_BOX.minLatitude && CENTER_BOX.maxLatitude <= CITY_BOX.maxLatitude);
  assert.ok(CENTER_BOX.minLongitude >= CITY_BOX.minLongitude && CENTER_BOX.maxLongitude <= CITY_BOX.maxLongitude);
  assert.equal(MAP_LIMIT, 500);
});

test('C4: los dos órdenes con estado y categoría, y la página profunda', () => {
  const filters = mineFilters({ items: [{ status: 'CLOSED', categoryId: 3 }, { status: 'ASSIGNED', categoryId: 5 }] });
  assert.deepEqual(filters, { status: 'CLOSED', categoryId: 3 });
  assert.deepEqual(mineParams('mine_filtered_desc', { filters }), { sort: 'createdAtDesc', status: 'CLOSED', categoryId: 3 });
  assert.deepEqual(mineParams('mine_filtered_asc', { filters }), { sort: 'createdAtAsc', status: 'CLOSED', categoryId: 3 });
  assert.deepEqual(mineParams('mine_deep', { deepToken: 't' }), { sort: 'createdAtDesc', pageToken: 't' });
  assert.throws(() => mineParams('mine_deep', {}), /pageToken/);
  assert.throws(() => mineFilters({ items: [] }), /no tiene incidencias/);
});

test('operations.json: cada operación tiene SLO, su runner y está en las dos condiciones', () => {
  assert.deepEqual(CONFIG.order.filter(name => !(name in OPERATIONS) && !(name in VOLUME_OPERATIONS)), []);
  for (const name of CONFIG.order) {
    assert.ok(sloFor(name).latency.p99 > 0);
    assert.ok(new RegExp(`^  ${name}: `, 'm').test(SCRIPT), `volume.js no tiene runner para ${name}`);
    assert.match(name, /^[a-z_]+$/, 'consoleSummary solo lee nombres de minúsculas y guiones bajos');
  }
  // base mide las 14. sin-indices solo lo que los índices de la 014 cambian (C1, C2 y el alta): C4 y C5 usan otros índices
  assert.deepEqual(CONFIG.conditions.base.operations, CONFIG.order);
  assert.deepEqual(CONFIG.conditions['sin-indices'].operations, [
    'inbox_default', 'inbox_filtered', 'inbox_cursor', 'inbox_department', 'map_center', 'map_city', 'create_incident']);
  for (const condition of ['base', 'sin-indices']) assert.equal(CONFIG.conditions[condition].seedC5, true);
  assert.equal(CONFIG.conditions['sin-indices'].dropQueryIndexes, true);
  assert.equal(CONFIG.conditions.base.dropQueryIndexes, undefined);
  assert.equal(CONFIG.script, 'volume.js');
});

test('C3 no se mide con k6: solo con explain.mjs', () => {
  assert.ok(!CONFIG.order.some(name => name.includes('duplicate')));
});

test('los nombres de las variantes no chocan con los de las ocho del DD-007, salvo el alta', () => {
  assert.deepEqual(Object.keys(VOLUME_OPERATIONS).filter(name => name in OPERATIONS), []);
});

test('C4: la página profunda baja hasta 1.000 filas y prueba tamaños de página decrecientes', async () => {
  const { DEEP_MAX_ROWS, DEEP_PAGE_SIZES, deepPages } = await import('./variants.mjs');
  assert.deepEqual([...DEEP_PAGE_SIZES], [...DEEP_PAGE_SIZES].sort((a, b) => b - a));
  assert.equal(DEEP_PAGE_SIZES.at(-1), 1, 'el último tamaño sirve con cualquier ciudadano que tenga dos incidencias');
  for (const size of DEEP_PAGE_SIZES) assert.ok(deepPages(size) * size >= DEEP_MAX_ROWS);
  assert.equal(deepPages(100), 10);
});

test('sin-indices es un subconjunto de base, sin C4 ni C5, y mantiene inbox_department', () => {
  const base = CONFIG.conditions.base.operations;
  const sin = CONFIG.conditions['sin-indices'].operations;
  assert.ok(sin.every(name => base.includes(name)));
  assert.ok(sin.includes('inbox_department'));
  assert.deepEqual(sin.filter(name => /^(mine_|attachments_|comments_)/.test(name)), []);
  assert.equal(base.length, 14);
  assert.equal(sin.length, 7);
});
