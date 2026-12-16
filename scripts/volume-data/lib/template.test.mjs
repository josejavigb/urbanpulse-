import assert from 'node:assert/strict'
import { EventEmitter } from 'node:events'
import { describe, it } from 'node:test'
import { readConfig } from './args.mjs'
import { DISTRIBUTION } from './distribution.mjs'
import {
  BackendError, backendEnv, createTemplate, dataFiles, ensurePortIsFree, loadSql, recreateDatabaseSql, waitForBackend,
} from './template.mjs'

const config = { ...readConfig({}), backendTimeoutSeconds: 10 }
// Sin red ni señales reales en los tests
const quiet = { probe: async () => {}, signals: new EventEmitter() }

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
      ...quiet,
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
      ...quiet,
      start: () => fakeProcess(),
      wait: async () => { throw new BackendError('no responde') },
      stop: async () => { stopped = true },
    }), BackendError)
    assert.equal(stopped, true)
    assert.equal(psql.calls.length, 1)
  })

  it('no toca ninguna base si el puerto del backend ya está ocupado', async () => {
    const psql = fakePsql()
    let started = false
    await assert.rejects(createTemplate(1000, { config, psql }, {
      ...quiet,
      probe: async () => { throw new BackendError('ocupado') },
      start: () => { started = true; return fakeProcess() },
    }), BackendError)
    assert.equal(started, false)
    assert.equal(psql.calls.length, 0)
  })

  it('para el backend si se interrumpe la orden (Ctrl+C)', async () => {
    const signals = new EventEmitter()
    const events = []
    let release
    const pending = createTemplate(1000, { config, psql: fakePsql() }, {
      probe: async () => {},
      signals,
      start: () => fakeProcess(),
      wait: () => new Promise(resolve => { release = resolve }),
      stop: async () => { events.push('stop') },
      exit: code => { events.push(`exit ${code}`) },
    })
    await new Promise(resolve => setImmediate(resolve))
    signals.emit('SIGINT')
    await new Promise(resolve => setImmediate(resolve))
    assert.deepEqual(events, ['stop', 'exit 130'])
    release()
    await pending
    assert.equal(signals.listenerCount('SIGINT'), 0)
  })

  it('el puerto está libre si nadie contesta, y ocupado si contesta cualquier cosa', async () => {
    await ensurePortIsFree(18080, { fetchImpl: async () => { throw new Error('ECONNREFUSED') } })
    await assert.rejects(ensurePortIsFree(18080, { fetchImpl: async () => ({ ok: false, status: 404 }) }),
      /Ya hay algo escuchando en el puerto 18080/)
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
    assert.match(env.JWT_PRIVATE_KEY, /^[A-Za-z0-9+/]+=*$/)
    assert.match(env.JWT_PUBLIC_KEY, /^[A-Za-z0-9+/]+=*$/)
    assert.equal('JWT_SECRET' in env, false)
  })

  it('pasa DB_PASSWORD y el par de claves solo si están en el entorno', () => {
    const env = backendEnv({ ...config, dbPassword: 'p', jwtPrivateKey: 'k', jwtPublicKey: 'K' }, 'x', {})
    assert.equal(env.DB_PASSWORD, 'p')
    assert.equal(env.JWT_PRIVATE_KEY, 'k')
    assert.equal(env.JWT_PUBLIC_KEY, 'K')
  })

  it('con solo una de las dos claves, genera un par de un solo uso', () => {
    const env = backendEnv({ ...config, jwtPrivateKey: 'k' }, 'x', {})
    assert.notEqual(env.JWT_PRIVATE_KEY, 'k')
    assert.ok(env.JWT_PUBLIC_KEY.length > 100)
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

describe('SQL de la carga', () => {
  it('los ficheros numerados en orden, sin 00-dataset-info.sql ni verify.sql', async () => {
    const files = await dataFiles()
    assert.equal(files[0], '01-session.sql')
    assert.equal(files.at(-1), '90-dataset-info.sql')
    assert.deepEqual(files, [...files].sort())
    assert.ok(!files.includes('00-dataset-info.sql'))
    assert.ok(files.every(name => /^\d{2}-/.test(name)))
  })

  it('una sola sesión: primero las variables de psql y después cada fichero', async () => {
    const sql = await loadSql({ size: 1000, seed: 7, referenceDate: '2026-11-01' })
    const lines = sql.split('\n')
    assert.deepEqual(lines.slice(0, 3), ["\\set seed '7'", "\\set size '1000'", "\\set reference_date '2026-11-01'"])
    assert.equal(lines[3], `\\set distribution '${JSON.stringify(DISTRIBUTION)}'`)
    assert.ok(sql.indexOf('setseed') < sql.indexOf('create temp table vd_draws'))
  })
})
