import { parseArgs } from 'node:util'

// Órdenes y configuración de la carga por SQL (spec incidents/010, contrato y criterio 11). Un error aquí termina con
// código 2 sin tocar ninguna base. Las contraseñas no tienen valor por defecto: solo se leen del entorno.
export const DEFAULTS = Object.freeze({
  seed: 42,
  // Fecha de referencia fija (decisión 7): con la misma, dos generaciones de días distintos dan los mismos datos
  referenceDate: '2026-11-01',
  service: 'postgres',
  dbUser: 'urbanpulse',
  // Base propia de las mediciones: restore nunca reemplaza por defecto la de desarrollo (urbanpulse)
  workDatabase: 'urbanpulse_bench',
  jdbcBase: 'jdbc:postgresql://localhost:5432/',
  backendPort: 18080,
  backendTimeoutSeconds: 600,
})

export const MIN_SIZE = 1_000
export const MAX_SIZE = 1_000_000
export const TEMPLATE_PREFIX = 'urbanpulse_ref_'
// Base de desarrollo: restore nunca la reemplaza
export const DEV_DATABASE = 'urbanpulse'

export const HELP = `Carga de datos por SQL para los experimentos de volumen y la demo (spec incidents/010).

Uso:
  node scripts/volume-data/volume.mjs generate --size <N> [--seed <S>] [--reference-date <AAAA-MM-DD>]
  node scripts/volume-data/volume.mjs restore <N>
  node scripts/volume-data/volume.mjs verify [<base>]

Órdenes:
  generate   Crea la plantilla ${TEMPLATE_PREFIX}<N> con el esquema de la aplicación, carga N incidencias
             (de ${MIN_SIZE} a ${MAX_SIZE}), rellena dataset_info y ejecuta verify
  restore    Reemplaza la base de trabajo por una copia de ${TEMPLATE_PREFIX}<N> y dice cuánto ha tardado
  verify     Comprueba las reglas del dominio en una base (por defecto, la de trabajo)

Opciones de generate:
  --seed <S>                 Semilla, de 0 a 2147483647 (por defecto ${DEFAULTS.seed})
  --reference-date <fecha>   Las fechas caen en los 12 meses anteriores (por defecto ${DEFAULTS.referenceDate})
  --help                     Esta ayuda

Variables de entorno (todas opcionales):
  VOLUME_DB_SERVICE          Servicio de PostgreSQL en docker compose (por defecto ${DEFAULTS.service})
  DB_USER                    Usuario de PostgreSQL (por defecto ${DEFAULTS.dbUser})
  VOLUME_WORK_DB             Base de las mediciones que reemplaza restore (por defecto ${DEFAULTS.workDatabase});
                             nunca puede ser la de desarrollo (${DEV_DATABASE}) ni una plantilla
  VOLUME_DB_JDBC             Dirección JDBC de PostgreSQL sin la base, para el backend (por defecto ${DEFAULTS.jdbcBase})
  DB_PASSWORD                Contraseña que recibe el backend al crear el esquema; sin valor, la de application.yml
  JWT_PRIVATE_KEY            Par de claves del backend al crear el esquema (las dos, de node scripts/jwt-keys.mjs);
  JWT_PUBLIC_KEY             sin ellas, un par aleatorio de un solo uso
  VOLUME_BACKEND_PORT        Puerto del backend al crear el esquema (por defecto ${DEFAULTS.backendPort})
  VOLUME_BACKEND_TIMEOUT     Segundos que se espera al backend (por defecto ${DEFAULTS.backendTimeoutSeconds})
`

export class ArgsError extends Error {}

const DATABASE_NAME = /^[a-z_][a-z0-9_]{0,62}$/

export function integer(name, value, min, max) {
  if (!/^\d+$/.test(value)) throw new ArgsError(`${name} tiene que ser un número entero: "${value}"`)
  const number = Number(value)
  if (number < min || number > max) throw new ArgsError(`${name} tiene que estar entre ${min} y ${max}: ${number}`)
  return number
}

/** Una fecha AAAA-MM-DD que existe en el calendario. */
function date(name, value) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value)
  const parsed = match && new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])))
  if (!parsed || parsed.toISOString().slice(0, 10) !== value) {
    throw new ArgsError(`${name} tiene que ser una fecha AAAA-MM-DD: "${value}"`)
  }
  return value
}

function databaseName(name, value) {
  if (!DATABASE_NAME.test(value)) {
    throw new ArgsError(`${name} tiene que ser un nombre de base en minúsculas, cifras y "_": "${value}"`)
  }
  return value
}

/** Nombre de la plantilla de un tamaño. */
export function templateName(size) {
  return `${TEMPLATE_PREFIX}${size}`
}

/**
 * Configuración que sale del entorno, con sus valores por defecto. DB_PASSWORD, JWT_PRIVATE_KEY y JWT_PUBLIC_KEY no
 * tienen valor por defecto: si no están, quedan sin definir.
 */
export function readConfig(env) {
  const workDatabase = databaseName('VOLUME_WORK_DB', env.VOLUME_WORK_DB || DEFAULTS.workDatabase)
  if (workDatabase.startsWith(TEMPLATE_PREFIX)) {
    throw new ArgsError(`VOLUME_WORK_DB no puede ser una plantilla (${TEMPLATE_PREFIX}…): "${workDatabase}"`)
  }
  if (workDatabase === DEV_DATABASE) {
    throw new ArgsError(`VOLUME_WORK_DB no puede ser la base de desarrollo: "${workDatabase}"`)
  }
  return {
    service: env.VOLUME_DB_SERVICE || DEFAULTS.service,
    dbUser: env.DB_USER || DEFAULTS.dbUser,
    workDatabase,
    jdbcBase: env.VOLUME_DB_JDBC || DEFAULTS.jdbcBase,
    dbPassword: env.DB_PASSWORD || undefined,
    jwtPrivateKey: env.JWT_PRIVATE_KEY || undefined,
    jwtPublicKey: env.JWT_PUBLIC_KEY || undefined,
    backendPort: env.VOLUME_BACKEND_PORT
      ? integer('VOLUME_BACKEND_PORT', env.VOLUME_BACKEND_PORT, 1024, 65535)
      : DEFAULTS.backendPort,
    backendTimeoutSeconds: env.VOLUME_BACKEND_TIMEOUT
      ? integer('VOLUME_BACKEND_TIMEOUT', env.VOLUME_BACKEND_TIMEOUT, 10, 3600)
      : DEFAULTS.backendTimeoutSeconds,
  }
}

export function parse(argv, options) {
  try {
    return parseArgs({ args: argv, strict: true, allowPositionals: true, options })
  } catch (error) {
    const option = /'(--?[^'\s]+)/.exec(error.message)?.[1] ?? ''
    if (error.code === 'ERR_PARSE_ARGS_UNKNOWN_OPTION') throw new ArgsError(`Parámetro desconocido: ${option}`)
    if (error.code === 'ERR_PARSE_ARGS_INVALID_OPTION_VALUE') throw new ArgsError(`Falta el valor de ${option}`)
    throw new ArgsError(error.message)
  }
}

/**
 * La orden y sus parámetros, o { help: true }. Lanza ArgsError si la orden o algún parámetro no son válidos.
 * argv no incluye node ni el script.
 */
export function readArgs(argv) {
  const [command, ...rest] = argv
  if (command === undefined || command === '--help' || command === 'help') return { help: true }
  if (command === 'generate') {
    const { values, positionals } = parse(rest, {
      size: { type: 'string' },
      seed: { type: 'string' },
      'reference-date': { type: 'string' },
      help: { type: 'boolean' },
    })
    if (values.help) return { help: true }
    if (positionals.length > 0) throw new ArgsError(`Sobra "${positionals[0]}": generate usa --size <N>`)
    if (values.size === undefined) throw new ArgsError('generate necesita --size <N>')
    return {
      help: false,
      command,
      size: integer('--size', values.size, MIN_SIZE, MAX_SIZE),
      seed: values.seed === undefined ? DEFAULTS.seed : integer('--seed', values.seed, 0, 2 ** 31 - 1),
      referenceDate: values['reference-date'] === undefined
        ? DEFAULTS.referenceDate
        : date('--reference-date', values['reference-date']),
    }
  }
  if (command === 'restore') {
    const { values, positionals } = parse(rest, { help: { type: 'boolean' } })
    if (values.help) return { help: true }
    if (positionals.length !== 1) throw new ArgsError('restore necesita el tamaño: restore <N>')
    return { help: false, command, size: integer('El tamaño', positionals[0], MIN_SIZE, MAX_SIZE) }
  }
  if (command === 'verify') {
    const { values, positionals } = parse(rest, { help: { type: 'boolean' } })
    if (values.help) return { help: true }
    if (positionals.length > 1) throw new ArgsError(`Sobra "${positionals[1]}": verify admite una sola base`)
    return {
      help: false,
      command,
      database: positionals.length === 1 ? databaseName('La base', positionals[0]) : undefined,
    }
  }
  throw new ArgsError(`Orden desconocida: "${command}". Las órdenes son generate, restore y verify`)
}
