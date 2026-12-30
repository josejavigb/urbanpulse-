import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  assertDropped, dropIndexesSql, dropQueryIndexes, existingIndexesSql, indexNamesFrom, queryIndexNames, QueryIndexesError,
} from './query-indexes.mjs'

const fakePsql = answers => {
  const calls = []
  return { calls, run: async (database, sql) => { calls.push({ database, sql }); return answers.shift() ?? '' } }
}

test('saca los nombres de los índices de la migración real, sin escribirlos a mano', async () => {
  const names = await queryIndexNames()
  assert.deepEqual(names, [
    'incidents_priority_rank_created_idx', 'incidents_open_priority_rank_created_idx', 'incidents_open_location_idx'])
})

test('no toca el índice de reporter_created, que es de otra migración', async () => {
  assert.ok(!(await queryIndexNames()).some(name => name.includes('reporter')))
  assert.ok(!dropIndexesSql(await queryIndexNames()).includes('reporter'))
})

test('ignora los comentarios y los índices únicos cuentan', () => {
  const sql = '-- create index fantasma on t (a);\ncreate unique index a_idx on t (a);\nCREATE INDEX b_idx\n  ON t (b) where x;'
  assert.deepEqual(indexNamesFrom(sql), ['a_idx', 'b_idx'])
})

test('un SQL sin índices es un error', () => {
  assert.throws(() => indexNamesFrom('alter table t add column c int;'), QueryIndexesError)
})

test('genera un DROP INDEX por nombre y rechaza nombres raros', () => {
  assert.equal(dropIndexesSql(['a_idx', 'b_idx']), 'drop index if exists a_idx;\ndrop index if exists b_idx;\n')
  assert.throws(() => dropIndexesSql(['a; drop table incidents']), QueryIndexesError)
  assert.throws(() => existingIndexesSql(['x y']), QueryIndexesError)
})

test('borra y comprueba que ya no están', async () => {
  const psql = fakePsql(['', '0\n'])
  const names = await dropQueryIndexes(psql, 'urbanpulse_bench', async () => 'create index a_idx on t (a);')
  assert.deepEqual(names, ['a_idx'])
  assert.match(psql.calls[0].sql, /drop index if exists a_idx;/)
  assert.match(psql.calls[1].sql, /pg_indexes where indexname in \('a_idx'\)/)
})

test('si alguno sigue en la base, falla', async () => {
  await assert.rejects(assertDropped(fakePsql(['2\n']), 'urbanpulse_bench', ['a_idx', 'b_idx']), /Siguen en urbanpulse_bench 2 de los 2/)
})

test('sin la migración, falla con un mensaje claro', async () => {
  await assert.rejects(queryIndexNames(async () => { throw new Error('ENOENT') }), /No existe la migración de índices/)
})
