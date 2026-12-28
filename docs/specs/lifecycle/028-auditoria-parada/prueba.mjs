#!/usr/bin/env node
// Prueba con el servicio de auditoría parado (spec lifecycle/028): la aplicación sigue funcionando y, al volver, no
// falta ni se repite ningún registro. Monta su propio entorno con prueba.compose.yml.
// Uso: node docs/specs/lifecycle/028-auditoria-parada/prueba.mjs
// Termina con 0 si todo va bien, 1 si falla alguna comprobación y 70 si no puede terminar o quitar sus contenedores.
import { spawn, spawnSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { join, resolve } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'
import { fileURLToPath } from 'node:url'
import { generateJwtKeys } from '../../../../scripts/jwt-keys.mjs'
import { createPsql } from '../../../../scripts/volume-data/lib/psql.mjs'

const HERE = fileURLToPath(new URL('.', import.meta.url))
const ROOT = resolve(HERE, '../../../..')
const COMPARE = join(ROOT, 'scripts/audit-compare/compare.mjs')
const API = 'http://127.0.0.1:29080/api/v1'
const DATABASE = 'urbanpulse_outage'
const WARM_UP_INCIDENTS = 20
const INCIDENTS = 50 // en cada fase: con el alta y la validación, 100 acciones
const LOGS_WAIT_SECONDS = 60
const RECOVERY_WAIT_SECONDS = 180
const COMPARE_MARGIN_MS = 61_000 // audit-compare no mira el último minuto

// Ctrl+C corta lo que esté en marcha, y la prueba acaba por el camino de siempre: parar el entorno y salir con 70
const interruption = new AbortController()
const { signal } = interruption
process.on('SIGINT', () => interruption.abort())

const log = message => console.log(`[${new Date().toLocaleTimeString('es-ES')}] ${message}`)

/** Ejecuta un programa sin enseñar su salida. Devuelve su código y lo que ha escrito. */
function run(command, args) {
  return new Promise((done, fail) => {
    const child = spawn(command, args, { cwd: ROOT, stdio: ['ignore', 'pipe', 'pipe'], signal })
    let output = ''
    for (const stream of [child.stdout, child.stderr]) {
      stream.setEncoding('utf8')
      stream.on('data', chunk => { output += chunk })
    }
    child.on('error', fail)
    child.on('close', code => done({ code, output: output.trim() }))
  })
}

/** Ejecuta docker compose. Si falla, la prueba no puede seguir: enseña las últimas líneas. */
async function compose(...args) {
  const { code, output } = await run('docker', ['compose', ...args])
  if (code !== 0) throw new Error(`"docker compose ${args.join(' ')}":\n${output.split('\n').slice(-15).join('\n')}`)
}

/** El entorno de todos los procesos hijos: proyecto nuevo y secretos de un solo uso, que no se guardan en ningún sitio. */
function prepareEnv(project) {
  const secret = () => randomBytes(32).toString('hex')
  Object.assign(process.env, generateJwtKeys(), {
    COMPOSE_FILE: join(HERE, 'prueba.compose.yml'),
    COMPOSE_PROJECT_NAME: project,
    COMPOSE_DISABLE_ENV_FILE: 'true',
    AUDIT_SERVICE_KEY: secret(),
    DB_USER: 'urbanpulse',
    DB_NAME: DATABASE,
    DB_PASSWORD: secret(),
    AUDIT_DB_USER: 'audit',
    AUDIT_DB_PASSWORD: secret(),
  })
}

/** Quita los contenedores de este proyecto y dice si ha podido. Los volúmenes se quedan: borrarlos lo decide la persona. */
function stopEnvironment(project) {
  log(`Quitando los contenedores de ${project}...`)
  const down = spawnSync('docker', ['compose', 'down'], { stdio: 'ignore' })
  if (down.status !== 0) console.error(`No se han podido quitar: docker compose -p ${project} ps`)
  const volumes = spawnSync('docker', ['volume', 'ls', '-q', '--filter', `label=com.docker.compose.project=${project}`],
    { encoding: 'utf8' }).stdout?.trim().split('\n').filter(Boolean) ?? []
  if (volumes.length > 0) console.log(`Quedan estos volúmenes, por si quieres borrarlos: ${volumes.join(' ')}`)
  return down.status === 0
}

// --- Lo que hay en las dos bases: solo lecturas ---

const application = createPsql({ service: 'postgres', dbUser: 'urbanpulse' })
const auditService = createPsql({ service: 'audit-db', dbUser: 'audit' })

const lines = output => output.split('\n').map(line => line.trim()).filter(Boolean)
const readApplication = async sql => lines(await application.run(DATABASE, `${sql};\n`, { tuplesOnly: true }))
const readAudit = async sql => lines(await auditService.run('audit', `${sql};\n`, { tuplesOnly: true }))

const countLogs = async () => Number(await readApplication('select count(*) from audit_logs'))

/** Los eventos que esperan para enviarse al servicio de auditoría. */
const pendingEvents = () => readApplication(`select serialized_event::jsonb ->> 'eventId' from event_publication
  where completion_date is null and listener_id like '%AuditDeliveryListener%'`)

/** Los eventos que el servicio ya ha guardado. */
const receivedEvents = () => readAudit('select event_id from audit_events')

/** Las tres tablas resumen en una línea, para compararlas con lo que ha hecho la prueba. */
async function summaries() {
  const byType = await readAudit("select type || '=' || sum(action_count) from activity_by_day group by type order by type")
  const byStaff = await readAudit("select 'personal=' || coalesce(sum(action_count), 0) from staff_activity_by_day")
  const periods = await readAudit("select 'periodos ' || status || '=' || count(*) from incident_state_periods group by status")
  return [...byType, ...byStaff, ...periods].join(', ')
}

const expectedSummaries = ({ created, validated }) =>
  `INCIDENT_CREATED=${created}, INCIDENT_VALIDATED=${validated}, personal=${validated}, periodos REPORTED=${validated}`

const sameIds = (a, b) => a.length === b.length && new Set([...a, ...b]).size === a.length

/** Mira cada segundo si ya se cumple. Devuelve los segundos que ha tardado, o null si se acaba el tiempo. */
async function waitUntil(condition, maxSeconds) {
  const started = Date.now()
  while (!await condition()) {
    if (Date.now() - started > maxSeconds * 1000) return null
    await sleep(1000, undefined, { signal })
  }
  return (Date.now() - started) / 1000
}

// --- Las acciones, por la API ---

async function post(path, body, token) {
  const started = performance.now()
  const response = await fetch(`${API}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) },
    body: JSON.stringify(body),
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  })
  const answer = await response.json()
  return { status: response.status, body: answer, ms: performance.now() - started }
}

/** Entra con un usuario de ejemplo del perfil dev, con su contraseña de desarrollo. */
async function login(email) {
  const { status, body } = await post('/auth/login', { email, password: 'urbanpulse-dev' })
  if (status !== 200) throw new Error(`${email} no ha podido entrar: ${status}`)
  return body.accessToken
}

let placed = 0

/** El siguiente punto de una rejilla de 12 columnas, con unos 440 metros entre puntos. No repite ninguno entre fases. */
function nextPoint() {
  const row = Math.floor(placed / 12)
  const column = placed % 12
  placed++
  return { latitude: 36.70 + row * 0.004, longitude: -4.48 + column * 0.005 }
}

/** Un ciudadano crea incidencias y un operador las valida, de una en una. Apunta lo que tarda cada acción. */
async function useApplication({ citizen, operator }, incidents) {
  const times = { create: [], validate: [], failures: 0 }
  for (let i = 0; i < incidents; i++) {
    try {
      // Repartidas por la ciudad: en el mismo punto, cada alta se compararía con todas las anteriores
      const created = await post('/incidents', {
        title: 'Prueba con la auditoría parada',
        ...nextPoint(),
        locationSource: 'MAP',
      }, citizen)
      if (created.status !== 201) throw new Error('alta')
      times.create.push(created.ms)
      const validated = await post(`/incidents/${created.body.id}:validate`, { reason: 'Prueba' }, operator)
      if (validated.status !== 200) throw new Error('validación')
      times.validate.push(validated.ms)
    } catch {
      signal.throwIfAborted()
      times.failures++
    }
  }
  return times
}

// --- La prueba ---

const checks = []

function check(name, ok, detail) {
  checks.push(ok)
  log(`${ok ? 'BIEN' : 'MAL '} ${name}${ok ? '' : `: ${detail}`}`)
}

async function outage() {
  log('Construyendo y arrancando...')
  await compose('build')
  await compose('up', '-d', '--wait')
  const [since] = await readApplication(`select to_char(now() at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"')`)
  const users = { citizen: await login('ciudadano@urbanpulse.dev'), operator: await login('operador@urbanpulse.dev') }

  log('Con la auditoría en marcha...')
  const warmUp = await useApplication(users, WARM_UP_INCIDENTS)
  const running = await useApplication(users, INCIDENTS)
  const expectedLogs = 2 * (WARM_UP_INCIDENTS + INCIDENTS)
  const ready = await waitUntil(
    async () => await countLogs() === expectedLogs && (await pendingEvents()).length === 0, LOGS_WAIT_SECONDS)
  if (ready === null) throw new Error('Antes de la caída quedan acciones sin registrar o sin enviar')
  const receivedBefore = await receivedEvents()

  log('Parando audit-service...')
  await compose('stop', 'audit-service')
  const actions = 2 * INCIDENTS
  const stopped = await useApplication(users, INCIDENTS)
  const lastActionAt = Date.now()
  check(`1. Con el servicio parado, las ${actions} acciones responden bien`, stopped.failures === 0,
    `han fallado ${stopped.failures}`)
  const logged = await waitUntil(async () => await countLogs() === expectedLogs + actions, LOGS_WAIT_SECONDS)
  const pending = await pendingEvents()
  const receivedDuring = await receivedEvents()
  check(`2. Las ${actions} están en audit_logs, pendientes de enviar, y al servicio no llega ninguna`,
    logged !== null && pending.length === actions && receivedDuring.length === receivedBefore.length,
    `audit_logs tiene ${await countLogs() - expectedLogs}, hay ${pending.length} pendientes y han llegado ${
      receivedDuring.length - receivedBefore.length}`)

  log('Cortando la aplicación y arrancándola otra vez...')
  await compose('kill', 'backend')
  await compose('up', '-d', '--wait', 'backend')
  const pendingAfterKill = await pendingEvents()
  const receivedAfterKill = await receivedEvents()
  check(`3. Tras el corte, la aplicación arranca y siguen pendientes los mismos ${actions}`,
    pendingAfterKill.length === actions && sameIds(pendingAfterKill, pending)
      && receivedAfterKill.length === receivedBefore.length,
    `hay ${pendingAfterKill.length} pendientes y han llegado ${receivedAfterKill.length - receivedBefore.length}`)

  log('Arrancando audit-service y esperando a que se ponga al día...')
  await compose('up', '-d', '--wait', 'audit-service')
  const recovery = await waitUntil(async () => (await pendingEvents()).length === 0, RECOVERY_WAIT_SECONDS)
  check('4. Los envíos pendientes llegan a cero solos', recovery !== null,
    `quedan ${(await pendingEvents()).length} tras ${RECOVERY_WAIT_SECONDS} s`)
  const before = new Set(receivedBefore)
  const arrived = (await receivedEvents()).filter(id => !before.has(id))
  check(`5. Al servicio llegan exactamente los ${actions} que estaban pendientes`,
    arrived.length === actions && sameIds(arrived, pending),
    `han llegado ${arrived.length}, y ${pending.filter(id => !arrived.includes(id)).length} de los pendientes faltan`)

  await sleep(Math.max(0, lastActionAt + COMPARE_MARGIN_MS - Date.now()), undefined, { signal })
  const comparison = await run(process.execPath, [COMPARE, '--since', since])
  check('6. audit-compare no encuentra diferencias', comparison.code === 0,
    `termina con ${comparison.code}\n${comparison.output}`)

  const phases = [warmUp, running, stopped]
  const total = action => phases.reduce((sum, phase) => sum + phase[action].length, 0)
  const expected = expectedSummaries({ created: total('create'), validated: total('validate') })
  const actual = await summaries()
  check('7. Las tablas resumen cuadran con lo que se ha hecho', actual === expected,
    `\n  se esperaba ${expected}\n  hay          ${actual}`)
  return { running, stopped, recovery }
}

function percentile(values, fraction) {
  const sorted = [...values].sort((a, b) => a - b)
  return sorted[Math.ceil(sorted.length * fraction) - 1]
}

function report({ running, stopped, recovery }) {
  const row = (name, times) => `| ${name} | ${times.length} | ${
    [0.5, 0.95, 1].map(fraction => times.length > 0 ? percentile(times, fraction).toFixed(1) : '-').join(' | ')} |`
  return [
    '| Acción | Veces | Mediana (ms) | p95 (ms) | Máximo (ms) |',
    '|---|---|---|---|---|',
    row('Crear, auditoría en marcha', running.create),
    row('Crear, auditoría parada', stopped.create),
    row('Validar, auditoría en marcha', running.validate),
    row('Validar, auditoría parada', stopped.validate),
    '',
    `En ponerse al día, desde que el servicio está listo: ${recovery === null ? 'no lo ha hecho' : `${recovery.toFixed(0)} s`}`,
  ].join('\n')
}

async function main() {
  // El registro de auditoría no se puede vaciar: cada ejecución, un proyecto y unos volúmenes nuevos
  const project = `urbanpulse-outage-${new Date().toISOString().replace(/\D/g, '').slice(0, 14)}`
  prepareEnv(project)
  let exitCode = 70
  try {
    console.log(`\n${report(await outage())}\n`)
    exitCode = checks.every(Boolean) ? 0 : 1
  } catch (failure) {
    console.error(signal.aborted ? 'Prueba interrumpida.' : `No se ha podido terminar la prueba. ${failure.message}`)
  }
  const removed = stopEnvironment(project)
  return exitCode === 0 && !removed ? 70 : exitCode
}

process.exitCode = await main()
