import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  assertWorkDatabase, checkDropped, k6EnvLines, parseWorstDepartment, prepareDatabase, seededCountsSql, USER_EXISTS_SQL,
  WORST_DEPARTMENT_SQL,
} from './prepare.mjs';

const MIGRATION = 'create index a_idx on incidents (a);\ncreate index b_idx on incidents (b);';
const CONTEXT = JSON.stringify({
  referenceTs: '2026-11-01T00:00:00.000Z', categoryId: 3, c5IncidentId: 7,
  reporter: { id: 5, count: 40, status: 'CLOSED', categoryId: 3, cursor: { createdAt: '2026-05-01T00:00:00.000000Z', id: 99 } },
  openIncident: { id: 8, latitude: 36.7, longitude: -4.4 } });

/** psql de mentira: responde según el SQL y apunta lo que recibe. */
function fakePsql({ userExists = 't\n', counts = '2020|2020\n', existing = '0\n', department = '4|1200\n' } = {}) {
  const calls = [];
  return { calls, async run(database, sql) {
    calls.push({ database, sql });
    if (sql.startsWith('drop index')) return '';
    if (sql.startsWith('select count(*) from pg_indexes')) return existing;
    if (sql.startsWith('-- explain:context')) return `${CONTEXT}\n`;
    if (sql === USER_EXISTS_SQL) return userExists;
    if (sql.includes('insert into attachments')) return '';
    if (sql.startsWith('select (select count(*) from attachments')) return counts;
    if (sql === WORST_DEPARTMENT_SQL) return department;
    throw new Error(`SQL inesperado: ${sql.slice(0, 60)}`);
  } };
}
const readText = async () => MIGRATION;

test('sin campos pedidos no borra ni siembra: solo lee el contexto', async () => {
  const psql = fakePsql();
  const prepared = await prepareDatabase({ psql, database: 'urbanpulse_bench', readText });
  assert.deepEqual(prepared.changes, { droppedIndexes: [], seededC5: null });
  assert.ok(psql.calls.every(c => !c.sql.startsWith('drop index') && !c.sql.includes('insert into')));
  assert.deepEqual(prepared.k6Env, { C5_INCIDENT_ID: '7', DEPARTMENT_ID: '4', CATEGORY_ID: '3', REFERENCE_DATE: '2026-11-01' });
});

test('dropIndexes borra los de la migración antes de leer nada y lo anota', async () => {
  const psql = fakePsql();
  const prepared = await prepareDatabase({ psql, database: 'urbanpulse_bench', dropIndexes: true, readText });
  assert.deepEqual(prepared.changes.droppedIndexes, ['a_idx', 'b_idx']);
  assert.match(psql.calls[0].sql, /drop index if exists a_idx;\ndrop index if exists b_idx;/);
});

test('seedC5 siembra con seedSql sobre la incidencia de C5 y comprueba cuántas filas hay', async () => {
  const psql = fakePsql();
  const prepared = await prepareDatabase({ psql, database: 'urbanpulse_bench', seedC5: true, readText });
  const seed = psql.calls.find(c => c.sql.includes('insert into attachments'));
  assert.match(seed.sql, /select 7, 1, 'seed-' \|\| 7/);
  assert.match(seed.sql, /analyze comments;/);
  assert.deepEqual(prepared.changes.seededC5, { incidentId: 7, attachments: 2020, comments: 2020 });
});

test('si el usuario 1 no existe, no siembra', async () => {
  const psql = fakePsql({ userExists: 'f\n' });
  await assert.rejects(prepareDatabase({ psql, database: 'urbanpulse_bench', seedC5: true, readText }), /usuario 1 no existe/);
  assert.ok(psql.calls.every(c => !c.sql.includes('insert into attachments')));
});

test('si la siembra deja menos filas de las esperadas, falla', async () => {
  await assert.rejects(prepareDatabase({ psql: fakePsql({ counts: '10|2020\n' }), database: 'urbanpulse_bench', seedC5: true, readText }),
    /dejó 10 adjuntos y 2020 comentarios/);
});

test('si siguen los índices tras borrarlos, falla', async () => {
  await assert.rejects(prepareDatabase({ psql: fakePsql({ existing: '1\n' }), database: 'urbanpulse_bench', dropIndexes: true, readText }),
    /Siguen en urbanpulse_bench 1 de los 2/);
});

test('nunca prepara una plantilla ni la base de desarrollo', async () => {
  for (const database of ['urbanpulse_ref_10000', 'urbanpulse', '']) {
    assert.throws(() => assertWorkDatabase(database), /solo prepara la base de mediciones/);
    await assert.rejects(prepareDatabase({ psql: fakePsql(), database, dropIndexes: true, readText }), /solo prepara/);
  }
  assert.doesNotThrow(() => assertWorkDatabase('urbanpulse_bench'));
});

test('checkDropped pasa con 0 índices y falla si queda alguno', async () => {
  await checkDropped({ psql: fakePsql(), database: 'urbanpulse_bench', readText });
  await assert.rejects(checkDropped({ psql: fakePsql({ existing: '3\n' }), database: 'urbanpulse_bench', readText }), /Siguen/);
});

test('departamento del peor caso y variables de k6', () => {
  assert.deepEqual(parseWorstDepartment('4|1200\n'), { id: 4, count: 1200 });
  assert.throws(() => parseWorstDepartment('\n'), /no tiene asignaciones activas/);
  assert.deepEqual(k6EnvLines({ k6Env: { C5_INCIDENT_ID: '7', DEPARTMENT_ID: '4' } }), ['C5_INCIDENT_ID=7', 'DEPARTMENT_ID=4']);
  assert.deepEqual(k6EnvLines({}), []);
  assert.throws(() => seededCountsSql('7; drop table incidents'), /no válida/);
});
