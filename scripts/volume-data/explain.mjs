#!/usr/bin/env node
// Planes de las consultas de incidents sobre los datos de volumen (spec incidents/014). Restaura la plantilla de un
// tamaño, ejecuta C1 a C5 con EXPLAIN (ANALYZE, BUFFERS) y guarda los resultados en docs/specs/incidents/014-...
// Uso: node scripts/volume-data/explain.mjs --help, o scripts/volume-data/README.md.
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { cpus, totalmem } from 'node:os'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { ArgsError, integer, MAX_SIZE, MIN_SIZE, parse, readConfig } from './lib/args.mjs'
import {
  ENVIRONMENT_SQL, ExplainError, INDEX_SIZES_SQL, markdown, parseIndexSizes, parseRuns, measureSql, summarize, writesSql,
} from './lib/explain.mjs'
import { createPsql, PsqlError } from './lib/psql.mjs'
import { CONTEXT_SQL, loadQuerySql, parseContext, QueryError, selectQueries } from './lib/queries.mjs'
import { dropQueryIndexes, QUERY_INDEXES_MIGRATION, QueryIndexesError } from './lib/query-indexes.mjs'
import { restore, RestoreError } from './lib/restore.mjs'
import { ROOT } from './lib/template.mjs'

export const SCRIPT_VERSION = 'explain-1'
export const RESULTS_DIR = join(ROOT, 'docs', 'specs', 'incidents', '014-indices-de-consultas', 'resultados')
export const MIGRATION = QUERY_INDEXES_MIGRATION
const PHASES = ['antes', 'despues', 'sin-indices']
export const MIGRATED_SQL = "select exists (select 1 from information_schema.columns where table_name = 'incidents' and column_name = 'priority_rank');\n"

export const HELP = `Planes de las consultas de incidents sobre los datos de volumen (spec incidents/014).

Uso:
  node scripts/volume-data/explain.mjs --size <N> --phase antes|despues|sin-indices [--writes] [--all]

Restaura la plantilla urbanpulse_ref_<N> en la base de trabajo (se niega si no está verificada), ejecuta C1 a C5 con
EXPLAIN (ANALYZE, BUFFERS) y guarda <N>-<fase>.json y .md en docs/specs/incidents/014-indices-de-consultas/resultados.

Opciones:
  --size <N>         Tamaño de la plantilla, de ${MIN_SIZE} a ${MAX_SIZE}
  --phase <fase>     antes: el esquema de la plantilla; despues: aplica antes la migración de índices;
                     sin-indices: la plantilla ya migrada, con los índices de la migración borrados (experimento 4)
  --writes           Mide también insertar incidencias y el tamaño de cada índice
  --all              Mide las 16 formas de C4, no solo las habituales
  --help             Esta ayuda

Las variables de entorno son las de volume.mjs (VOLUME_WORK_DB, VOLUME_DB_SERVICE, DB_USER).
`

/** Los parámetros de explain.mjs, o { help: true }. Lanza ArgsError si no son válidos. */
export function readExplainArgs(argv) {
  const { values, positionals } = parse(argv, {
    size: { type: 'string' },
    phase: { type: 'string' },
    writes: { type: 'boolean' },
    all: { type: 'boolean' },
    help: { type: 'boolean' },
  })
  if (values.help) return { help: true }
  if (positionals.length > 0) throw new ArgsError(`Parámetro desconocido: ${positionals[0]}`)
  if (values.size === undefined) throw new ArgsError('Falta --size')
  if (!PHASES.includes(values.phase)) throw new ArgsError(`--phase tiene que ser ${PHASES.join(' o ')}`)
  return {
    size: integer('--size', values.size, MIN_SIZE, MAX_SIZE),
    phase: values.phase,
    writes: Boolean(values.writes),
    all: Boolean(values.all),
  }
}

export function machine() {
  const cores = cpus()
  return `${cores[0]?.model?.trim() ?? 'CPU desconocida'}, ${cores.length} hilos, ${Math.round(totalmem() / 1073741824)} GB de RAM`
}

/** Restaura, mide y devuelve el informe. Lanza RestoreError, PsqlError, QueryError o ExplainError si algo falla. */
export async function measure(args, {
  config, psql, log, now = Date.now, readText = path => readFile(path, 'utf8'), restoreImpl = restore,
}) {
  const db = config.workDatabase
  await restoreImpl(args.size, { config, psql, log })
  // Una plantilla generada con esta migración ya en target/classes trae los índices: no sirve para el antes, y en el
  // después no se vuelve a aplicar
  const migrated = (await psql.run(db, MIGRATED_SQL, { tuplesOnly: true })).trim() === 't'
  if (migrated && args.phase === 'antes') {
    throw new ExplainError(`La plantilla ya tiene la migración de índices: para el antes, genérala sin ella (README, ./mvnw clean)`)
  }
  let droppedIndexes
  if (args.phase === 'sin-indices') {
    // Las consultas usan priority_rank, que crea la migración: sin ella no hay nada que borrar y C1 y C2 no se ejecutan
    if (!migrated) throw new ExplainError('La plantilla no tiene la migración de índices (priority_rank): sin-indices necesita una plantilla migrada')
    droppedIndexes = await dropQueryIndexes(psql, db)
    log(`Índices borrados: ${droppedIndexes.join(', ')}`)
  }
  let migrationMs
  if (args.phase === 'despues' && migrated) {
    log('La plantilla ya tiene la migración de índices: no se vuelve a aplicar')
  } else if (args.phase === 'despues') {
    let migration
    try {
      migration = await readText(MIGRATION)
    } catch {
      throw new ExplainError(`No existe la migración de índices: ${MIGRATION}`)
    }
    const started = now()
    await psql.run(db, migration)
    migrationMs = now() - started
    log(`Migración de índices aplicada en ${(migrationMs / 1000).toFixed(1)} s`)
  }
  await psql.run(db, 'analyze;\n')
  const ctx = parseContext(await psql.run(db, CONTEXT_SQL, { tuplesOnly: true }))
  const environment = JSON.parse((await psql.run(db, ENVIRONMENT_SQL, { tuplesOnly: true })).trim())

  const results = []
  for (const query of selectQueries({ all: args.all })) {
    const sql = await loadQuerySql(query.file)
    const params = query.params(ctx)
    for (const mode of query.modes) {
      log(`${query.id} (${mode})…`)
      const output = await psql.run(db, measureSql(query, mode, sql, params, ctx), { tuplesOnly: true })
      results.push({ id: query.id, group: query.group, title: query.title, mode, ...summarize(parseRuns(output)) })
    }
  }

  let writes
  let indexSizes
  if (args.writes) {
    const [run] = parseRuns(await psql.run(db, writesSql(), { tuplesOnly: true }))
    writes = { executionMs: Math.round(run['Execution Time'] * 1000) / 1000 }
    indexSizes = parseIndexSizes(await psql.run(db, INDEX_SIZES_SQL, { tuplesOnly: true }))
  }

  return {
    script: SCRIPT_VERSION,
    measuredAt: new Date(now()).toISOString(),
    size: args.size,
    phase: args.phase,
    machine: machine(),
    environment,
    migrationMs,
    droppedIndexes,
    context: ctx,
    results,
    writes,
    indexSizes,
  }
}

/** Ejecuta explain.mjs y devuelve el código de salida: 0 bien, 1 si falla, 2 con parámetros no válidos. */
export async function main(argv, {
  env = process.env, log = console.log, error = console.error, psql, measureImpl = measure, resultsDir = RESULTS_DIR,
} = {}) {
  let args
  let config
  try {
    args = readExplainArgs(argv)
    if (args.help) {
      log(HELP)
      return 0
    }
    config = readConfig(env)
  } catch (failure) {
    if (failure instanceof ArgsError) {
      error(`${failure.message}\n\n${HELP}`)
      return 2
    }
    throw failure
  }
  let report
  try {
    report = await measureImpl(args, { config, psql: psql ?? createPsql(config), log })
  } catch (failure) {
    if (failure instanceof PsqlError) {
      error(`Error de PostgreSQL: ${failure.message}`)
      return 1
    }
    if (failure instanceof RestoreError || failure instanceof QueryError || failure instanceof ExplainError
      || failure instanceof QueryIndexesError) {
      error(failure.message)
      return 1
    }
    throw failure
  }
  await mkdir(resultsDir, { recursive: true })
  const base = join(resultsDir, `${args.size}-${args.phase}`)
  await writeFile(`${base}.json`, `${JSON.stringify(report, null, 2)}\n`)
  await writeFile(`${base}.md`, markdown(report))
  log(`Resultados en ${base}.md`)
  return 0
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exitCode = await main(process.argv.slice(2))
}
