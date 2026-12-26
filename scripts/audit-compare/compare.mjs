#!/usr/bin/env node
// Compara audit_logs del monolito con el registro del servicio de auditoría (spec lifecycle/022). Solo lee.
// Uso y códigos de salida: node scripts/audit-compare/compare.mjs --help, o scripts/audit-compare/README.md.
import { pathToFileURL } from 'node:url'
import { ArgsError, parse } from '../volume-data/lib/args.mjs'
import { createPsql, PsqlError } from '../volume-data/lib/psql.mjs'
import { diff } from './lib/diff.mjs'
import { CUTOFF_SQL, MONOLITH_SQL, parseMonolith, parseRows, SERVICE_SQL } from './lib/queries.mjs'

export const EXIT_USAGE = 64
export const EXIT_FAILURE = 70
export const LIST_LIMIT = 50

export const HELP = `Compara audit_logs con el registro del servicio de auditoría (spec lifecycle/022). Solo lee.

Uso:
  node scripts/audit-compare/compare.mjs --since <instante>

Opciones:
  --since <instante>   Obligatorio. Fecha ISO 8601 con zona, por ejemplo 2026-12-21T09:00:00Z. Se compara desde
                       ese instante hasta un minuto antes de ahora
  --help               Esta ayuda

Códigos de salida:
  0   Los dos registros son iguales
  1   Hay diferencias: algo falta, sobra, es distinto o fue rechazado
  2   No hay diferencias, pero quedan eventos en camino: repítelo más tarde
  ${EXIT_USAGE}  Parámetros no válidos
  ${EXIT_FAILURE}  No se ha podido comparar

Variables de entorno (todas opcionales):
  DB_USER              Usuario de la base del monolito (por defecto urbanpulse)
  DB_NAME              Base del monolito (por defecto urbanpulse)
  AUDIT_DB_USER        Usuario de la base del servicio (por defecto audit)
`

const INSTANT = /^(\d{4})-(\d{2})-(\d{2})T([01]\d|2[0-3]):[0-5]\d(:[0-5]\d(\.\d{1,9})?)?(Z|[+-](0\d|1[0-4]):?[0-5]\d)$/

/** Un instante ISO 8601 con zona y una fecha que existe en el calendario. */
function instant(value) {
  const match = INSTANT.exec(value)
  const day = match && new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])))
  if (!day || day.toISOString().slice(0, 10) !== value.slice(0, 10)) {
    throw new ArgsError(`--since tiene que ser un instante ISO 8601 con zona: "${value}"`)
  }
  return value
}

/** { since } o { help: true }. Lanza ArgsError si algún parámetro no es válido. */
export function readArgs(argv) {
  const { values, positionals } = parse(argv, { since: { type: 'string' }, help: { type: 'boolean' } })
  if (values.help) return { help: true }
  if (positionals.length > 0) throw new ArgsError(`Sobra "${positionals[0]}"`)
  if (values.since === undefined) throw new ArgsError('Falta --since <instante>')
  return { help: false, since: instant(values.since) }
}

/** Las dos bases, cada una en su servicio de docker compose. */
export function readConfig(env) {
  return {
    monolith: { service: 'postgres', dbUser: env.DB_USER || 'urbanpulse', database: env.DB_NAME || 'urbanpulse' },
    audit: { service: 'audit-db', dbUser: env.AUDIT_DB_USER || 'audit', database: 'audit' },
  }
}

/**
 * Lee los dos registros. El orden importa: primero el monolito y después el servicio, para que un evento que llega
 * entre las dos lecturas no salga como falta.
 */
async function read(since, { monolith, audit }, psqlFactory) {
  const monolithPsql = psqlFactory(monolith)
  const until = (await monolithPsql.run(monolith.database, CUTOFF_SQL, { tuplesOnly: true })).trim()
  // Sin intervalo no hay nada que comparar, y "Sin diferencias" engañaría: pasa si se escribe la hora local con Z
  if (new Date(since) >= new Date(until)) {
    throw new ArgsError(`--since tiene que ser anterior a ${until}, hasta donde se compara`)
  }
  const options = { tuplesOnly: true, variables: { since, until } }
  const { logs, pending, rejected } = parseMonolith(await monolithPsql.run(monolith.database, MONOLITH_SQL, options))
  const events = parseRows(await psqlFactory(audit).run(audit.database, SERVICE_SQL, options))
  return { until, records: { logs, events, pending, rejected } }
}

function section(title, items, describe = item => item) {
  if (items.length === 0) return []
  const lines = ['', `${title} (${items.length}):`, ...items.slice(0, LIST_LIMIT).map(item => `  ${describe(item)}`)]
  if (items.length > LIST_LIMIT) lines.push(`  … y ${items.length - LIST_LIMIT} más`)
  return lines
}

const VERDICTS = {
  0: 'Sin diferencias.',
  1: 'Hay diferencias.',
  2: 'Sin diferencias, pero quedan eventos en camino: repítelo más tarde.',
}

/** El resumen: solo identificadores de evento, tipos de diferencia y nombres de campos. */
export function report(result, { since, until }) {
  return [
    `Desde ${since} hasta ${until}: ${result.compared} eventos comparados.`,
    VERDICTS[result.exitCode],
    ...section('Falta en el servicio', result.missing),
    ...section('Sobra en el servicio', result.extra),
    ...section('Distinto', result.different, ({ eventId, fields }) => `${eventId}: ${fields.join(', ')}`),
    ...section('Rechazado por el servicio', result.rejected),
    ...section('En camino', result.pending),
  ].join('\n')
}

/** Solo la línea del error de psql, sin el resto de su salida. */
function shortMessage(message) {
  const lines = message.split('\n')
  return (lines.find(line => line.includes('ERROR')) ?? lines[0]).slice(0, 200)
}

/** Ejecuta la comparación y devuelve el código de salida. psqlFactory se sustituye en los tests. */
export async function main(argv, { env = process.env, log = console.log, error = console.error, psqlFactory = createPsql } = {}) {
  let args
  try {
    args = readArgs(argv)
  } catch (failure) {
    if (!(failure instanceof ArgsError)) throw failure
    error(`${failure.message}\n\n${HELP}`)
    return EXIT_USAGE
  }
  if (args.help) {
    log(HELP)
    return 0
  }
  try {
    const { until, records } = await read(args.since, readConfig(env), psqlFactory)
    const result = diff(records)
    log(report(result, { since: args.since, until }))
    return result.exitCode
  } catch (failure) {
    if (failure instanceof ArgsError) {
      error(failure.message)
      return EXIT_USAGE
    }
    // Cualquier fallo sale con su código: un 1 significaría "hay diferencias". Sin el texto de otros errores, que
    // podría llevar datos de las filas leídas
    error(failure instanceof PsqlError
      ? `Error de PostgreSQL: ${shortMessage(failure.message)}`
      : `No se ha podido comparar (${failure.name})`)
    return EXIT_FAILURE
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exitCode = await main(process.argv.slice(2))
}
