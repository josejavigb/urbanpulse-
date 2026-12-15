import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { verifyTemplate } from './verify.mjs'

const MARK = 'update dataset_info set verified_at = now()'

function fakePsql(verifyOutput) {
  const calls = []
  return {
    calls,
    async run(database, sql) {
      calls.push({ database, sql })
      return sql.includes(MARK) ? '' : verifyOutput
    },
  }
}

function context(psql) {
  return { psql, log: () => {}, error: () => {} }
}

describe('final de generate: verify y marca de plantilla verificada', () => {
  it('regresión: con una regla incumplida no marca la plantilla y generate termina con error', async () => {
    const psql = fakePsql('1|Primera regla|0|\n2|Segunda regla|3|4, 5, 6\n')
    const failed = await verifyTemplate('urbanpulse_ref_1000', context(psql))

    assert.equal(failed, true)
    assert.ok(psql.calls.every(call => !call.sql.includes(MARK)))
  })

  it('con todas las reglas en 0 filas marca la plantilla como verificada', async () => {
    const psql = fakePsql('1|Primera regla|0|\n2|Segunda regla|0|\n')
    const failed = await verifyTemplate('urbanpulse_ref_1000', context(psql))

    assert.equal(failed, false)
    const marks = psql.calls.filter(call => call.sql.includes(MARK))
    assert.deepEqual(marks.map(call => call.database), ['urbanpulse_ref_1000'])
  })
})
