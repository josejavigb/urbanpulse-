import { parseArgs } from 'node:util'

// Parámetros del script (spec identity/010, criterio 8). Un error aquí termina con código 2 sin llamar a la API.
export const DEFAULTS = { baseUrl: 'http://localhost:8080', incidents: 2000, citizens: 300, seed: 42, concurrency: 8 }

export const HELP = `Datos sintéticos de la demo de UrbanPulse (spec identity/010).

Uso: node scripts/demo-data/generate.mjs [opciones]

Necesita el backend arrancado con el perfil dev (usuarios de ejemplo y personal de la demo).

Opciones:
  --base-url <url>      Dirección del backend (por defecto ${DEFAULTS.baseUrl})
  --incidents <n>       Incidencias que se crean (por defecto ${DEFAULTS.incidents})
  --citizens <n>        Ciudadanos que se registran (por defecto ${DEFAULTS.citizens})
  --seed <n>            Semilla: la misma da el mismo plan (por defecto ${DEFAULTS.seed})
  --concurrency <n>     Incidencias que se trabajan a la vez, de 1 a 64 (por defecto ${DEFAULTS.concurrency})
  --help                Esta ayuda
`

export class ArgsError extends Error {}

// http(s), sin espacios ni consulta ni fragmento: el script le añade /api/v1/...
function validBaseUrl(value) {
  if (/\s/.test(value)) return false
  try {
    const url = new URL(value)
    return (url.protocol === 'http:' || url.protocol === 'https:') && url.search === '' && url.hash === ''
  } catch {
    return false
  }
}

function integer(name, value, min, max) {
  if (!/^-?\d+$/.test(value)) throw new ArgsError(`--${name} tiene que ser un número entero: "${value}"`)
  const number = Number(value)
  if (number < min || number > max) throw new ArgsError(`--${name} tiene que estar entre ${min} y ${max}: ${number}`)
  return number
}

/** Los parámetros con sus valores por defecto, o { help: true }. Lanza ArgsError si alguno no es válido. */
export function readArgs(argv) {
  let values
  try {
    ({ values } = parseArgs({
      args: argv,
      strict: true,
      options: {
        'base-url': { type: 'string' },
        incidents: { type: 'string' },
        citizens: { type: 'string' },
        seed: { type: 'string' },
        concurrency: { type: 'string' },
        help: { type: 'boolean' },
      },
    }))
  } catch (error) {
    // Los mensajes de parseArgs vienen en inglés: se dicen en español los dos casos habituales
    const option = /'(--?[^'\s]+)/.exec(error.message)?.[1] ?? ''
    if (error.code === 'ERR_PARSE_ARGS_UNKNOWN_OPTION') throw new ArgsError(`Parámetro desconocido: ${option}`)
    if (error.code === 'ERR_PARSE_ARGS_INVALID_OPTION_VALUE') throw new ArgsError(`Falta el valor de ${option}`)
    if (error.code === 'ERR_PARSE_ARGS_UNEXPECTED_POSITIONAL') {
      throw new ArgsError(`Sobra "${/'([^']*)'/.exec(error.message)?.[1] ?? ''}": cada valor va detrás de su parámetro, por ejemplo --incidents 200`)
    }
    throw new ArgsError(error.message)
  }
  if (values.help) return { help: true }
  const baseUrl = values['base-url'] ?? DEFAULTS.baseUrl
  if (!validBaseUrl(baseUrl)) throw new ArgsError(`--base-url tiene que ser una URL http(s) sin consulta: "${baseUrl}"`)
  return {
    help: false,
    baseUrl: baseUrl.replace(/\/+$/, ''),
    incidents: values.incidents === undefined ? DEFAULTS.incidents : integer('incidents', values.incidents, 1, 100_000),
    citizens: values.citizens === undefined ? DEFAULTS.citizens : integer('citizens', values.citizens, 1, 10_000),
    seed: values.seed === undefined ? DEFAULTS.seed : integer('seed', values.seed, 0, 2 ** 31 - 1),
    concurrency: values.concurrency === undefined ? DEFAULTS.concurrency : integer('concurrency', values.concurrency, 1, 64),
  }
}
