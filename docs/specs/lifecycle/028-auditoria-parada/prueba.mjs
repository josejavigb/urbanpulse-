#!/usr/bin/env node
// Prueba con el servicio de auditoría parado (spec lifecycle/028): la aplicación sigue funcionando y, al volver, no
// falta ni se repite ningún registro. Monta su propio entorno con prueba.compose.yml.
// Uso: node docs/specs/lifecycle/028-auditoria-parada/prueba.mjs
// Termina con 0 si todo va bien, 1 si falla alguna comprobación y 70 si no puede terminar.
import { spawn, spawnSync } from 'node:child_process'
import { randomBytes } from 'node:crypto'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { generateJwtKeys } from '../../../../scripts/jwt-keys.mjs'

const HERE = fileURLToPath(new URL('.', import.meta.url))
const ROOT = resolve(HERE, '../../../..')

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
    DB_PASSWORD: secret(),
    AUDIT_DB_PASSWORD: secret(),
  })
}

/** Quita los contenedores de este proyecto. Los volúmenes se quedan: borrarlos lo decide la persona. */
function stopEnvironment(project) {
  log(`Quitando los contenedores de ${project}...`)
  const down = spawnSync('docker', ['compose', 'down'], { stdio: 'ignore' })
  if (down.status !== 0) console.error(`No se han podido quitar: docker compose -p ${project} ps`)
  const volumes = spawnSync('docker', ['volume', 'ls', '-q', '--filter', `label=com.docker.compose.project=${project}`],
    { encoding: 'utf8' }).stdout?.trim().split('\n').filter(Boolean) ?? []
  if (volumes.length > 0) console.log(`Quedan estos volúmenes, por si quieres borrarlos: ${volumes.join(' ')}`)
}

async function start() {
  log('Construyendo y arrancando...')
  await compose('build')
  await compose('up', '-d', '--wait')
}

async function main() {
  // El registro de auditoría no se puede vaciar: cada ejecución, un proyecto y unos volúmenes nuevos
  const project = `urbanpulse-outage-${new Date().toISOString().replace(/\D/g, '').slice(0, 14)}`
  prepareEnv(project)
  try {
    await start()
    return 0
  } catch (failure) {
    console.error(signal.aborted ? 'Prueba interrumpida.' : `No se ha podido terminar la prueba. ${failure.message}`)
    return 70
  } finally {
    stopEnvironment(project)
  }
}

process.exitCode = await main()
