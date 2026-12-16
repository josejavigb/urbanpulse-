import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { describe, it } from 'node:test'
import { fileURLToPath } from 'node:url'
import { ArgsError, DEFAULTS, readArgs, readConfig, templateName } from './args.mjs'
import { psqlArgs } from './psql.mjs'

const HERE = dirname(fileURLToPath(import.meta.url))

describe('órdenes (contrato de la spec)', () => {
  it('generate con el tamaño y los valores por defecto', () => {
    assert.deepEqual(readArgs(['generate', '--size', '1000']), {
      help: false, command: 'generate', size: 1000, seed: DEFAULTS.seed, referenceDate: DEFAULTS.referenceDate,
    })
  })

  it('generate con semilla y fecha de referencia', () => {
    assert.deepEqual(readArgs(['generate', '--size', '1000000', '--seed', '7', '--reference-date', '2025-02-28']), {
      help: false, command: 'generate', size: 1_000_000, seed: 7, referenceDate: '2025-02-28',
    })
  })

  it('restore con el tamaño', () => {
    assert.deepEqual(readArgs(['restore', '2000']), { help: false, command: 'restore', size: 2000 })
  })

  it('verify con y sin base', () => {
    assert.deepEqual(readArgs(['verify']), { help: false, command: 'verify', database: undefined })
    assert.deepEqual(readArgs(['verify', 'urbanpulse_ref_1000']),
      { help: false, command: 'verify', database: 'urbanpulse_ref_1000' })
  })

  it('sin orden o con --help, la ayuda', () => {
    assert.deepEqual(readArgs([]), { help: true })
    assert.deepEqual(readArgs(['--help']), { help: true })
    assert.deepEqual(readArgs(['generate', '--help']), { help: true })
  })

  it('la fecha de referencia por defecto es fija, no la de hoy (decisión 7)', () => {
    assert.match(DEFAULTS.referenceDate, /^\d{4}-\d{2}-\d{2}$/)
  })

  it('el nombre de la plantilla lleva el tamaño', () => {
    assert.equal(templateName(10000), 'urbanpulse_ref_10000')
  })

  for (const [args, why] of [
    [['crear'], 'orden desconocida'],
    [['generate'], 'generate sin tamaño'],
    [['generate', '--size', '999'], 'tamaño menor que 1.000'],
    [['generate', '--size', '1000001'], 'tamaño mayor que 1.000.000'],
    [['generate', '--size', 'mil'], 'tamaño que no es un número'],
    [['generate', '--size', '1e3'], 'tamaño en notación científica'],
    [['generate', '--size', '1000', '--seed', '-1'], 'semilla negativa'],
    [['generate', '--size', '1000', '--seed', '2147483648'], 'semilla demasiado grande'],
    [['generate', '--size', '1000', '--reference-date', '2026-02-30'], 'fecha que no existe'],
    [['generate', '--size', '1000', '--reference-date', '01/11/2026'], 'fecha con otro formato'],
    [['generate', '--size', '1000', '--sise', '5'], 'parámetro desconocido'],
    [['generate', '--size', '1000', '2000'], 'valor sin su parámetro'],
    [['restore'], 'restore sin tamaño'],
    [['restore', '1000', '2000'], 'restore con dos tamaños'],
    [['verify', 'Urbanpulse;drop'], 'base con caracteres no válidos'],
    [['verify', 'a', 'b'], 'verify con dos bases'],
  ]) {
    it(`rechaza: ${why}`, () => assert.throws(() => readArgs(args), ArgsError))
  }
})

describe('configuración (criterio 11)', () => {
  it('sin variables, los valores por defecto de docker compose', () => {
    assert.deepEqual(readConfig({}), {
      service: 'postgres',
      dbUser: 'urbanpulse',
      workDatabase: 'urbanpulse_bench',
      jdbcBase: 'jdbc:postgresql://localhost:5432/',
      dbPassword: undefined,
      jwtPrivateKey: undefined,
      jwtPublicKey: undefined,
      backendPort: DEFAULTS.backendPort,
      backendTimeoutSeconds: DEFAULTS.backendTimeoutSeconds,
    })
  })

  it('lee las variables de entorno', () => {
    assert.deepEqual(readConfig({
      VOLUME_DB_SERVICE: 'db', DB_USER: 'yo', VOLUME_WORK_DB: 'trabajo', VOLUME_DB_JDBC: 'jdbc:postgresql://db:5432/', DB_PASSWORD: 'p', JWT_PRIVATE_KEY: 'k', JWT_PUBLIC_KEY: 'K',
      VOLUME_BACKEND_PORT: '19090', VOLUME_BACKEND_TIMEOUT: '60',
    }), {
      service: 'db', dbUser: 'yo', workDatabase: 'trabajo', jdbcBase: 'jdbc:postgresql://db:5432/', dbPassword: 'p', jwtPrivateKey: 'k', jwtPublicKey: 'K',
      backendPort: 19090, backendTimeoutSeconds: 60,
    })
  })

  it('por defecto, restore reemplaza urbanpulse_bench y nunca la base de desarrollo', () => {
    assert.equal(DEFAULTS.workDatabase, 'urbanpulse_bench')
    assert.equal(readConfig({}).workDatabase, 'urbanpulse_bench')
  })

  it('regresión: DB_NAME ya no se lee, así que con DB_NAME=urbanpulse la base de trabajo sigue siendo urbanpulse_bench', () => {
    assert.equal(readConfig({ DB_NAME: 'urbanpulse' }).workDatabase, 'urbanpulse_bench')
  })

  it('regresión: la base de trabajo sale de VOLUME_WORK_DB', () => {
    assert.equal(readConfig({ VOLUME_WORK_DB: 'experimento' }).workDatabase, 'experimento')
  })

  it('regresión: la base de trabajo nunca puede ser la de desarrollo (urbanpulse)', () => {
    assert.throws(() => readConfig({ VOLUME_WORK_DB: 'urbanpulse' }), ArgsError)
  })

  it('la base de trabajo no puede ser una plantilla', () => {
    assert.throws(() => readConfig({ VOLUME_WORK_DB: 'urbanpulse_ref_1000' }), ArgsError)
  })

  it('rechaza un puerto o una espera no válidos', () => {
    assert.throws(() => readConfig({ VOLUME_BACKEND_PORT: '80' }), ArgsError)
    assert.throws(() => readConfig({ VOLUME_BACKEND_TIMEOUT: 'mucho' }), ArgsError)
  })

  it('ninguna contraseña ni secreto tiene valor por defecto en el código', () => {
    for (const key of Object.keys(DEFAULTS)) assert.doesNotMatch(key, /password|secret/i)
    const sources = [join(HERE, '..', 'volume.mjs'),
      ...readdirSync(HERE).filter(name => name.endsWith('.mjs') && !name.endsWith('.test.mjs')).map(name => join(HERE, name))]
    for (const file of sources) {
      // Ni siquiera la contraseña de desarrollo del perfil dev
      assert.doesNotMatch(readFileSync(file, 'utf8'), /urbanpulse-dev\b/, file)
    }
  })
})

describe('psql dentro del contenedor (decisión 9)', () => {
  it('ejecuta psql con docker compose, sin contraseña y parando en el primer error', () => {
    assert.deepEqual(
      psqlArgs({ service: 'postgres', dbUser: 'urbanpulse' }, 'urbanpulse_ref_1000', { variables: { size: 1000 }, tuplesOnly: true }),
      ['compose', 'exec', '-T', 'postgres', 'psql', '-X', '-q', '-v', 'ON_ERROR_STOP=1', '-U', 'urbanpulse', '-d',
        'urbanpulse_ref_1000', '-At', '-v', 'size=1000'])
  })
})
