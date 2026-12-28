// Almacén de adjuntos en Docker Compose (spec incidents/019, criterio 12): lee la configuración efectiva, sin
// arrancar nada ni usar el .env de la máquina.
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../../../', import.meta.url))

function compose(args, variables = {}) {
  const env = { ...process.env, COMPOSE_DISABLE_ENV_FILE: '1', ...variables }
  for (const name of Object.keys(env)) {
    const ours = /^(URBANPULSE_|BACKEND_|COMPOSE_(PROFILES|FILE|PROJECT_NAME)$)/.test(name)
    if (ours && !(name in variables)) delete env[name]
  }
  const result = spawnSync('docker', ['compose', ...args], { cwd: root, encoding: 'utf8', env })
  assert.equal(result.status, 0, 'Docker Compose debe poder interpretar la configuración')
  return result.stdout
}

const appConfig = variables => JSON.parse(compose(['--profile', 'app', 'config', '--format', 'json'], variables))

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
