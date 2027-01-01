import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { PsqlError } from '../volume-data/lib/psql.mjs'
import { LIST_LIMIT, main } from './compare.mjs'
import { CUTOFF_SQL, MONOLITH_SQL, SERVICE_SQL } from './lib/queries.mjs'

const SINCE = '2026-12-21T09:00:00Z'
const UNTIL = '2026-12-21T12:00:00.000000Z'

const row = (changes = {}) => ({
  eventId: 'e1', type: 'CATEGORY_UPDATED', occurredAt: '2026-12-21T10:00:00.000000Z', actorId: '1', incidentUuid: null,
  fromStatus: null, toStatus: null, relatedIncidentUuid: null, resourceType: 'CATEGORY', resourceId: '2', detailMd5: 'abc', ...changes,
})
const lines = rows => rows.map(item => JSON.stringify(item)).join('\n')

function fakePsql({ logs = [], events = [], failOn } = {}) {
  const calls = []
  const factory = config => ({
    async run(database, sql, options) {
      calls.push({ config, database, sql, options })
      if (failOn?.sql === sql) throw failOn.error
      if (sql === CUTOFF_SQL) return `${UNTIL}\n`
      if (sql === MONOLITH_SQL) return lines(logs.map(item => ({ kind: 'log', ...item })))
      return lines(events)
    },
  })
  return { calls, factory }
}

async function run(argv, psql = fakePsql(), env = {}) {
  const out = []
  const err = []
  const code = await main(argv, { env, log: text => out.push(text), error: text => err.push(text), psqlFactory: psql.factory })
  return { code, out: out.join('\n'), err: err.join('\n'), calls: psql.calls }
}

describe('parámetros', () => {
  it('--help explica el uso sin consultar nada', async () => {
    const { code, out, calls } = await run(['--help'])
    assert.equal(code, 0)
    assert.match(out, /--since <instante>/)
    assert.equal(calls.length, 0)
  })

  const invalid = [
    [], ['--since'], ['--since', 'ayer'], ['--since', '2026-12-21'], ['--since', '2026-12-21T09:00:00'],
    ['--since', '2026-02-30T09:00:00Z'], ['--since', '2026-12-21T25:00:00Z'], ['--since', "2026-12-21T09:00:00Z' or '1"],
    ['--since', SINCE, 'sobra'], ['--hasta', SINCE],
  ]
  for (const argv of invalid) {
    it(`con ${JSON.stringify(argv)} explica el uso, no consulta nada y sale con 64`, async () => {
      const { code, err, calls } = await run(argv)
      assert.equal(code, 64)
      assert.match(err, /Uso:/)
      assert.equal(calls.length, 0)
    })
  }

  it('admite una zona con desplazamiento', async () => {
    assert.equal((await run(['--since', '2026-12-21T10:00:00.5+01:00'])).code, 0)
  })

  it('un --since posterior al corte no da los registros por iguales: sale con 64', async () => {
    const { code, out, err, calls } = await run(['--since', '2026-12-21T12:00:00Z'])
    assert.equal(code, 64)
    assert.equal(out, '')
    assert.match(err, /anterior a/)
    assert.deepEqual(calls.map(call => call.sql), [CUTOFF_SQL])
  })
})

describe('comparación', () => {
  it('lee el corte, después el monolito y por último el servicio', async () => {
    const { code, out, calls } = await run(['--since', SINCE], fakePsql({ logs: [row()], events: [row({ hasText: true })] }))
    assert.equal(code, 0)
    assert.match(out, /1 eventos comparados\.\nSin diferencias\./)
    assert.deepEqual(calls.map(call => call.sql), [CUTOFF_SQL, MONOLITH_SQL, SERVICE_SQL])
    assert.deepEqual(calls.map(call => [call.config.service, call.config.dbUser, call.database]),
      [['postgres', 'urbanpulse', 'urbanpulse'], ['postgres', 'urbanpulse', 'urbanpulse'], ['audit-db', 'audit', 'audit']])
    for (const call of calls.slice(1)) assert.deepEqual(call.options.variables, { since: SINCE, until: UNTIL })
  })

  it('usa el usuario y la base del entorno', async () => {
    const { calls } = await run(['--since', SINCE], fakePsql(), { DB_USER: 'u', DB_NAME: 'b', AUDIT_DB_USER: 'a' })
    assert.deepEqual([calls[0].config.dbUser, calls[0].database, calls[2].config.dbUser, calls[2].database], ['u', 'b', 'a', 'audit'])
  })

  it('con diferencias dice el evento y los campos, sin valores, textos ni nombres', async () => {
    const secret = { type: 'SECRETO', actorId: '4242', detailMd5: 'huella', detail: 'texto privado', actorName: 'Ana Ruiz' }
    const { code, out } = await run(['--since', SINCE],
      fakePsql({ logs: [row()], events: [row({ ...secret, hasText: true })] }))
    assert.equal(code, 1)
    assert.match(out, /Distinto \(1\):\n  e1: type, actorId, detail/)
    assert.doesNotMatch(out, /SECRETO|4242|huella|texto privado|Ana|abc|CATEGORY/)
  })

  it(`lista como mucho ${LIST_LIMIT} por tipo y dice cuántos quedan`, async () => {
    const logs = Array.from({ length: LIST_LIMIT + 3 }, (_, i) => row({ eventId: `id-${i}` }))
    const { out } = await run(['--since', SINCE], fakePsql({ logs }))
    assert.match(out, /Falta en el servicio \(53\):/)
    assert.equal(out.match(/^  id-/gm).length, LIST_LIMIT)
    assert.match(out, /… y 3 más/)
  })

  it('un error de psql da un mensaje corto y sale con 70', async () => {
    const error = new PsqlError('psql:<stdin>:1: ERROR:  no existe la relación\nLINE 1: detalle largo')
    const { code, out, err } = await run(['--since', SINCE], fakePsql({ failOn: { sql: SERVICE_SQL, error } }))
    assert.equal(code, 70)
    assert.equal(out, '')
    assert.equal(err, 'Error de PostgreSQL: psql:<stdin>:1: ERROR:  no existe la relación')
  })

  it('cualquier otro fallo también sale con 70 y sin su texto', async () => {
    const error = new SyntaxError('Unexpected token en "texto privado"')
    const { code, err } = await run(['--since', SINCE], fakePsql({ failOn: { sql: MONOLITH_SQL, error } }))
    assert.equal(code, 70)
    assert.doesNotMatch(err, /privado/)
  })
})
