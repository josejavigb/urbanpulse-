import { spawn } from 'node:child_process'
import { readdir, readFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { setTimeout as delay } from 'node:timers/promises'
import { fileURLToPath } from 'node:url'
import { templateName } from './args.mjs'
import { DISTRIBUTION } from './distribution.mjs'
import { setVariablesSql } from './psql.mjs'
import { generateJwtKeys } from '../../jwt-keys.mjs'

// Base plantilla con el esquema de la aplicación (spec incidents/010, decisión 8): la crea vacía, arranca el backend
// contra ella con el perfil dev para que Flyway aplique las migraciones y cree los usuarios de ejemplo, y lo para.
// Después añade las dos tablas propias de la carga (sql/00-dataset-info.sql) y carga los datos con el resto del SQL.

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..')
export const SQL_DIR = join(ROOT, 'scripts', 'volume-data', 'sql')

export class BackendError extends Error {}

/** SQL que borra la plantilla si existe y la vuelve a crear vacía. Se ejecuta en la base postgres. */
export function recreateDatabaseSql(name) {
  return `drop database if exists "${name}" with (force);\ncreate database "${name}";\n`
}

/** Variables de entorno del backend para crear el esquema en la base: perfil dev, sin tareas ni importaciones. */
export function backendEnv(config, database, baseEnv = process.env) {
  const env = {
    ...baseEnv,
    SPRING_PROFILES_ACTIVE: 'dev',
    DB_URL: `${config.jdbcBase}${database}`,
    DB_USER: config.dbUser,
    // Par de claves de un solo uso si no vienen las dos: este backend no atiende a nadie y se para enseguida
    ...(config.jwtPrivateKey && config.jwtPublicKey
      ? { JWT_PRIVATE_KEY: config.jwtPrivateKey, JWT_PUBLIC_KEY: config.jwtPublicKey }
      : generateJwtKeys()),
    SERVER_PORT: String(config.backendPort),
    URBANPULSE_AUTO_CLOSE_CRON: '-',
    URBANPULSE_CONTEXT_IMPORT_ENABLED: 'false',
  }
  if (config.dbPassword !== undefined) env.DB_PASSWORD = config.dbPassword
  return env
}

/** Arranca el backend con Maven, como en docs/development.md. */
function startBackend(env) {
  const options = { cwd: ROOT, env, stdio: ['ignore', 'ignore', 'inherit'] }
  if (process.platform === 'win32') {
    return spawn(process.env.ComSpec || 'cmd.exe', ['/d', '/c', join(ROOT, 'mvnw.cmd'), '-q', 'spring-boot:run'], options)
  }
  // En su propio grupo de procesos, para poder pararlo con los que lance
  return spawn(join(ROOT, 'mvnw'), ['-q', 'spring-boot:run'], { ...options, detached: true })
}

/** Para el backend y los procesos que haya lanzado (Maven arranca otro java). */
function stopBackend(child) {
  return new Promise(resolve => {
    if (child.exitCode !== null) return resolve()
    child.once('exit', () => resolve())
    if (process.platform === 'win32') spawn('taskkill', ['/pid', String(child.pid), '/T', '/F'], { stdio: 'ignore' })
    else process.kill(-child.pid, 'SIGTERM')
  })
}

/**
 * Espera a que el backend responda en GET /api/v1/categories. Lanza BackendError si el proceso termina antes o si se
 * agota la espera.
 */
export async function waitForBackend(child, { port, timeoutSeconds }, { fetchImpl = fetch, sleep = delay, now = Date.now } = {}) {
  const deadline = now() + timeoutSeconds * 1000
  let exited = child.exitCode !== null
  child.once('exit', () => { exited = true })
  while (!exited) {
    try {
      // Con su propio límite: un proceso que acepta la conexión y no contesta no puede dejar esperando sin fin
      const response = await fetchImpl(`http://localhost:${port}/api/v1/categories`, { signal: AbortSignal.timeout(5000) })
      if (response.ok) return
    } catch {
      // Todavía no escucha
    }
    if (now() >= deadline) throw new BackendError(`El backend no ha respondido en ${timeoutSeconds} s (VOLUME_BACKEND_TIMEOUT)`)
    await sleep(2000)
  }
  throw new BackendError('El backend se ha parado antes de responder: revisa su salida de error')
}

/**
 * Lanza BackendError si ya hay algo escuchando en el puerto: la espera no sabría distinguirlo del backend que se arranca
 * (por ejemplo, otro que quedó en marcha).
 */
export async function ensurePortIsFree(port, { fetchImpl = fetch } = {}) {
  let answered = false
  try {
    await fetchImpl(`http://localhost:${port}/`, { signal: AbortSignal.timeout(2000) })
    answered = true
  } catch {
    // Nadie escucha
  }
  if (answered) {
    throw new BackendError(`Ya hay algo escuchando en el puerto ${port}: páralo o usa otro con VOLUME_BACKEND_PORT`)
  }
}

/**
 * Crea la plantilla del tamaño con el esquema de la aplicación y las tablas de la carga. Para el backend siempre:
 * también si falla y si se interrumpe la orden (Ctrl+C). Devuelve el nombre de la plantilla.
 */
export async function createTemplate(size, { config, psql, log = () => {} },
  { start = startBackend, stop = stopBackend, wait = waitForBackend, probe = ensurePortIsFree, signals = process,
    exit = code => process.exit(code) } = {}) {
  const name = templateName(size)
  await probe(config.backendPort)
  log(`Creando ${name}…`)
  await psql.run('postgres', recreateDatabaseSql(name))
  log('Arrancando el backend con el perfil dev para crear el esquema…')
  const backend = start(backendEnv(config, name))
  const interrupted = () => { stop(backend).finally(() => exit(130)) }
  signals.once('SIGINT', interrupted)
  signals.once('SIGTERM', interrupted)
  try {
    await wait(backend, { port: config.backendPort, timeoutSeconds: config.backendTimeoutSeconds })
  } finally {
    signals.off('SIGINT', interrupted)
    signals.off('SIGTERM', interrupted)
    await stop(backend)
  }
  await psql.run(name, await readFile(join(SQL_DIR, '00-dataset-info.sql'), 'utf8'))
  return name
}

/**
 * Ficheros de la carga, en orden: los numerados de sql/ salvo 00-dataset-info.sql, que va con el esquema.
 * VolumeDataIntegrationTest sigue la misma regla.
 */
export async function dataFiles(dir = SQL_DIR) {
  return (await readdir(dir)).filter(name => /^\d{2}-.+\.sql$/.test(name) && !name.startsWith('00-')).sort()
}

/** El SQL de la carga en una sola sesión de psql: las variables y después cada fichero en orden. */
export async function loadSql({ size, seed, referenceDate }, dir = SQL_DIR) {
  const variables = setVariablesSql({ seed, size, reference_date: referenceDate, distribution: JSON.stringify(DISTRIBUTION) })
  const files = await Promise.all((await dataFiles(dir)).map(name => readFile(join(dir, name), 'utf8')))
  return variables + files.join('\n')
}
