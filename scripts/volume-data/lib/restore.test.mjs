import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { readConfig } from './args.mjs'
import { restore, RestoreError } from './restore.mjs'

const INFO = 'e830170c66186613050cab4b8bdc27f5a53c207ab7a51c045e5244bdad84e8bf {"incidents": 1000}\n'

function fakePsql({ info = () => INFO, verified = () => 't\n', failCopy } = {}) {
  const calls = []
  return {
    calls,
    async run(database, sql) {
      calls.push({ database, sql })
      if (sql.includes('verified_at')) return verified(database)
      if (sql.includes('from dataset_info')) return info(database)
      if (failCopy) throw new Error(failCopy)
      return ''
    },
  }
}

function clock(...times) {
  return () => times.shift()
}

describe('restaurar (criterio 5)', () => {
  it('reemplaza la base de trabajo por una copia de la plantilla y mide lo que tarda', async () => {
    const psql = fakePsql()
    const elapsed = await restore(1000, { config: readConfig({}), psql }, { now: clock(1_000, 3_500) })

    assert.equal(elapsed, 2_500)
    // Primero se comprueba la plantilla (completa y verificada), después se copia y al final se compara la copia
    assert.deepEqual(psql.calls.map(call => call.database), ['urbanpulse_ref_1000', 'urbanpulse_ref_1000', 'postgres', 'urbanpulse_bench'])
    const copy = psql.calls[2]
    assert.match(copy.sql, /^\\set work_db 'urbanpulse_bench'\n\\set template_db 'urbanpulse_ref_1000'\n/)
    // La base de la restauración anterior se borra al empezar la nueva, y justo antes de copiarla
    assert.ok(copy.sql.indexOf('drop database if exists :"work_db"') < copy.sql.indexOf('create database :"work_db" template :"template_db"'))
    assert.doesNotMatch(copy.sql, /drop database[^;]*template_db/)
  })

  it('usa la base de trabajo configurada en VOLUME_WORK_DB', async () => {
    const psql = fakePsql()
    await restore(2000, { config: readConfig({ VOLUME_WORK_DB: 'experimento' }), psql }, { now: clock(0, 0) })
    assert.match(psql.calls[2].sql, /\\set work_db 'experimento'\n\\set template_db 'urbanpulse_ref_2000'/)
  })

  for (const work of ['postgres', 'template0', 'template1']) {
    it(`se niega a reemplazar ${work}`, async () => {
      const psql = fakePsql()
      await assert.rejects(restore(1000, { config: { ...readConfig({}), workDatabase: work }, psql }), RestoreError)
      assert.equal(psql.calls.length, 0)
    })
  }

  it('se niega a reemplazar una plantilla', async () => {
    const psql = fakePsql()
    await assert.rejects(
      restore(1000, { config: { ...readConfig({}), workDatabase: 'urbanpulse_ref_1000' }, psql }), RestoreError)
    assert.equal(psql.calls.length, 0)
  })

  it('falla si la copia no tiene la misma huella o los mismos recuentos que la plantilla', async () => {
    const psql = fakePsql({ info: database => (database === 'urbanpulse_bench' ? 'otra {}\n' : INFO) })
    await assert.rejects(restore(1000, { config: readConfig({}), psql }, { now: clock(0, 0) }), /no coincide/)
  })

  it('falla si la plantilla está a medias: sin dataset_info, la generación no terminó', async () => {
    const psql = fakePsql({ info: () => '\n' })
    await assert.rejects(restore(1000, { config: readConfig({}), psql }, { now: clock(0, 0) }), /está a medias/)
  })

  it('regresión: con la plantilla a medias, restore para sin ejecutar la copia y la base de trabajo se queda como estaba', async () => {
    const psql = fakePsql({ info: () => '\n' })
    await assert.rejects(restore(1000, { config: readConfig({}), psql }, { now: clock(0, 0) }), /está a medias/)
    assert.ok(psql.calls.length > 0)
    assert.ok(psql.calls.every(call => !call.sql.includes('create database :"work_db" template :"template_db"')))
  })

  it('regresión: con una plantilla sin verificar, restore para sin ejecutar la copia y la base de mediciones conserva sus datos', async () => {
    const psql = fakePsql({ verified: () => 'f\n' })
    await assert.rejects(restore(1000, { config: readConfig({}), psql }, { now: clock(0, 0) }), /no ha pasado verify/)
    assert.ok(psql.calls.length > 0)
    assert.ok(psql.calls.every(call => !call.sql.includes('create database :"work_db" template :"template_db"')))
  })

  it('comprueba que la plantilla no tiene sesiones antes de borrar la base de trabajo', async () => {
    const psql = fakePsql()
    await restore(1000, { config: readConfig({}), psql }, { now: clock(0, 0) })
    const sql = psql.calls[2].sql
    assert.ok(sql.indexOf('\\if :template_busy') < sql.indexOf('drop database if exists :"work_db"'))
  })

  it('dice qué hacer si la plantilla tiene sesiones abiertas', async () => {
    const psql = fakePsql({ failCopy: 'ERROR:  source database "urbanpulse_ref_1000" is being accessed by other users' })
    await assert.rejects(restore(1000, { config: readConfig({}), psql }, { now: clock(0, 0) }), /tiene sesiones abiertas/)
  })
})
