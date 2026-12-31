// Almacén de adjuntos en Docker Compose (spec incidents/019, criterios 12 y 13): lee la configuración efectiva, sin
// arrancar nada ni usar el .env de la máquina.
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../../../', import.meta.url))
const runScript = readFileSync(new URL('../run.sh', import.meta.url), 'utf8')

function compose(args, variables = {}) {
  const env = { ...process.env, COMPOSE_DISABLE_ENV_FILE: '1', ...variables }
  for (const name of Object.keys(env)) {
    const ours = /^(URBANPULSE_|BACKEND_|POSTGRES_EXPORTER_|DB_NAME$|COMPOSE_(PROFILES|FILE|PROJECT_NAME)$)/.test(name)
    if (ours && !(name in variables)) delete env[name]
  }
  const result = spawnSync('docker', ['compose', ...args], { cwd: root, encoding: 'utf8', env })
  assert.equal(result.status, 0, 'Docker Compose debe poder interpretar la configuración')
  return result.stdout
}

const appConfig = variables => JSON.parse(compose(['--profile', 'app', 'config', '--format', 'json'], variables))

/** Las dos variables con las que run.sh arranca el backend, leídas del propio script. */
function benchVariables() {
  return Object.fromEntries(['BACKEND_ATTACHMENTS_VOLUME', 'URBANPULSE_STORAGE_S3_BUCKET'].map(name => {
    const value = runScript.match(new RegExp(`^\\s*${name}=(\\S+)`, 'm'))?.[1]
    assert.ok(value, `run.sh debe fijar ${name}`)
    return [name, value]
  }))
}

const attachmentsVolume = config =>
  config.services.backend.volumes.find(volume => volume.target === '/data/attachments').source

test('withoutProfiles_onlyPostgresAndMailpit', () => {
  assert.deepEqual(compose(['config', '--services']).trim().split(/\r?\n/).sort(), ['mailpit', 'postgres'])
})

test('objectStore_hasFixedVersionOwnVolumeAndNoPorts', () => {
  const config = appConfig()
  const store = config.services['object-store']
  assert.match(store.image, /^chrislusf\/seaweedfs:\d+\.\d+$/)
  assert.equal(store.ports?.length ?? 0, 0)
  const data = store.volumes.find(volume => volume.target === '/data').source
  assert.equal(data, 'urbanpulse_objects')
  for (const [name, service] of Object.entries(config.services)) {
    if (name !== 'object-store') assert.ok((service.volumes ?? []).every(volume => volume.source !== data))
  }
})

test('defaultBackend_storesInTheObjectStoreWithoutWaitingForIt', () => {
  const { backend, 'object-store': store } = appConfig().services
  assert.equal(backend.environment.URBANPULSE_STORAGE_ACTIVE_LOCATION, 'OBJECT')
  assert.equal(backend.environment.URBANPULSE_STORAGE_S3_ENDPOINT, 'http://object-store:8333')
  assert.equal(backend.environment.URBANPULSE_STORAGE_S3_ACCESS_KEY, store.environment.AWS_ACCESS_KEY_ID)
  assert.equal(backend.environment.URBANPULSE_STORAGE_S3_SECRET_KEY, store.environment.AWS_SECRET_ACCESS_KEY)
  assert.ok(store.environment.AWS_ACCESS_KEY_ID && store.environment.AWS_SECRET_ACCESS_KEY)
  assert.ok(!('object-store' in backend.depends_on))
})

test('defaultBackend_usesTheUsualVolumeAndBucket', () => {
  const config = appConfig()
  assert.equal(attachmentsVolume(config), 'urbanpulse_attachments')
  assert.equal(config.services.backend.environment.URBANPULSE_STORAGE_S3_BUCKET, 'urbanpulse-attachments')
})

test('benchBackend_usesItsOwnVolumeAndBucket', () => {
  const variables = benchVariables()
  const config = appConfig(variables)
  assert.equal(attachmentsVolume(config), 'urbanpulse_bench_attachments')
  assert.equal(config.services.backend.environment.URBANPULSE_STORAGE_S3_BUCKET, 'urbanpulse-bench-attachments')
  // El almacén es el mismo contenedor: medir no lo cambia
  assert.deepEqual(config.services['object-store'], appConfig().services['object-store'])
})

test('bothBuckets_existBeforeTheFirstUpload', () => {
  const buckets = appConfig().services['object-store'].command
    .find(argument => argument.startsWith('-bucket=')).slice('-bucket='.length).split(',')
  assert.deepEqual(buckets.sort(), ['urbanpulse-attachments', benchVariables().URBANPULSE_STORAGE_S3_BUCKET].sort())
})

test('benchBackend_keepsReconciliationEnabled', () => {
  // La línea base de la v0.2.0 se midió con la conciliación activa, cada 10 minutos
  const { environment } = appConfig(benchVariables()).services.backend
  assert.ok(!('URBANPULSE_ATTACHMENTS_RECONCILE_CRON' in environment))
  assert.doesNotMatch(runScript, /RECONCILE_CRON|reconcile-cron/i)
  const application = readFileSync(new URL('../../../src/main/resources/application.yml', import.meta.url), 'utf8')
  assert.match(application, /reconcile-cron: \$\{URBANPULSE_ATTACHMENTS_RECONCILE_CRON:0 \*\/10 \* \* \* \*\}/)
})

const exporterUri = variables =>
  JSON.parse(compose(['--profile', 'observability', 'config', '--format', 'json'], variables))
    .services['postgres-exporter'].environment.DATA_SOURCE_URI

test('defaultExporter_readsTheDevelopmentDatabase', () => {
  assert.equal(exporterUri(), 'postgres:5432/urbanpulse?sslmode=disable')
})

test('benchExporter_readsTheMeasuredDatabase', { tag: 'regression' }, () => {
  // Las estadísticas por tabla de PostgreSQL son de cada base: el exportador tiene que leer la que mide run.sh (#439)
  const database = runScript.match(/^DATABASE=(\S+)/m)?.[1]
  assert.equal(database, 'urbanpulse_bench')
  const recreate = runScript.match(/^\s*POSTGRES_EXPORTER_DB_NAME="\$DATABASE"[^\n]*postgres-exporter[^\n]*$/m)
  assert.ok(recreate, 'run.sh debe recrear postgres-exporter apuntando a $DATABASE')
  assert.match(recreate[0], /--no-deps/)
  assert.equal(exporterUri({ POSTGRES_EXPORTER_DB_NAME: database }), 'postgres:5432/urbanpulse_bench?sslmode=disable')
})
