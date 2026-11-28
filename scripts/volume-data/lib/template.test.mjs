import assert from 'node:assert/strict'
import { EventEmitter } from 'node:events'
import { describe, it } from 'node:test'
import { readConfig } from './args.mjs'
import { BackendError, backendEnv, createTemplate, recreateDatabaseSql, waitForBackend } from './template.mjs'

const config = { ...readConfig({}), backendTimeoutSeconds: 10 }

function fakeProcess() {
  const child = new EventEmitter()
  child.exitCode = null
  child.exit = code => { child.exitCode = code; child.emit('exit', code) }
  return child
}

function fakePsql(failOn) {
  const calls = []
  return {
    calls,
    async run(database, sql) {
      calls.push({ database, sql })
      if (failOn && sql.includes(failOn)) throw new Error('fallo simulado')
      return ''
    },
  }
}

describe('plantilla con el esquema de la aplicación (decisión 8)', () => {
  it('crea la base con el nombre del tamaño, arranca el backend contra ella y lo para', async () => {
    const psql = fakePsql()
    const events = []
    const name = await createTemplate(1000, { config, psql }, {
      start: env => { events.push(`start ${env.DB_URL}`); return fakeProcess() },
      wait: async () => { events.push('wait') },
      stop: async () => { events.push('stop') },
    })
    assert.equal(name, 'urbanpulse_ref_1000')
    assert.equal(psql.calls[0].database, 'postgres')
    assert.equal(psql.calls[0].sql, recreateDatabaseSql('urbanpulse_ref_1000'))
    assert.deepEqual(events, ['start jdbc:postgresql://localhost:5432/urbanpulse_ref_1000', 'wait', 'stop'])
    assert.equal(psql.calls[1].database, 'urbanpulse_ref_1000')
    assert.match(psql.calls[1].sql, /create table dataset_info/)
    assert.match(psql.calls[1].sql, /create table volume_incident_districts/)
  })

  it('para el backend aunque no llegue a responder, y no sigue', async () => {
    const psql = fakePsql()
    let stopped = false
    await assert.rejects(createTemplate(1000, { config, psql }, {
      start: () => fakeProcess(),
      wait: async () => { throw new BackendError('no responde') },
      stop: async () => { stopped = true },
    }), BackendError)
    assert.equal(stopped, true)
    assert.equal(psql.calls.length, 1)
  })

  it('borra la plantilla anterior del mismo tamaño antes de crearla', () => {
    assert.equal(recreateDatabaseSql('urbanpulse_ref_1000'),
      'drop database if exists "urbanpulse_ref_1000" with (force);\ncreate database "urbanpulse_ref_1000";\n')
  })

  it('el backend arranca con el perfil dev, sin cierre automático ni importaciones', () => {
    const env = backendEnv(config, 'urbanpulse_ref_1000', {})
    assert.equal(env.SPRING_PROFILES_ACTIVE, 'dev')
    assert.equal(env.DB_URL, 'jdbc:postgresql://localhost:5432/urbanpulse_ref_1000')
    assert.equal(env.SERVER_PORT, String(config.backendPort))
    assert.equal(env.URBANPULSE_AUTO_CLOSE_CRON, '-')
    assert.equal(env.URBANPULSE_CONTEXT_IMPORT_ENABLED, 'false')
    assert.equal('DB_PASSWORD' in env, false)
    assert.ok(env.JWT_SECRET.length >= 32)
  })

  it('pasa DB_PASSWORD y JWT_SECRET solo si están en el entorno', () => {
    const env = backendEnv({ ...config, dbPassword: 'p', jwtSecret: 's' }, 'x', {})
    assert.equal(env.DB_PASSWORD, 'p')
    assert.equal(env.JWT_SECRET, 's')
  })
})

describe('espera al backend', () => {
  it('espera hasta que responde', async () => {
    let calls = 0
    await waitForBackend(fakeProcess(), { port: 18080, timeoutSeconds: 10 }, {
      fetchImpl: async url => {
        assert.equal(url, 'http://localhost:18080/api/v1/categories')
        calls += 1
        if (calls < 3) throw new Error('ECONNREFUSED')
        return { ok: true }
      },
      sleep: async () => {},
    })
    assert.equal(calls, 3)
  })

  it('falla si se agota la espera', async () => {
    let clock = 0
    await assert.rejects(waitForBackend(fakeProcess(), { port: 18080, timeoutSeconds: 10 }, {
      fetchImpl: async () => ({ ok: false }),
      sleep: async ms => { clock += ms },
      now: () => clock,
    }), /no ha respondido en 10 s/)
  })

  it('falla si el backend se para antes de responder', async () => {
    const child = fakeProcess()
    await assert.rejects(waitForBackend(child, { port: 18080, timeoutSeconds: 10 }, {
      fetchImpl: async () => { child.exit(1); throw new Error('ECONNREFUSED') },
      sleep: async () => {},
    }), /se ha parado antes de responder/)
  })
})
