import { buildExecute, buildPrepare, PLAN_MODES, seedSql } from './queries.mjs'

// Medir los planes de C1 a C5 (spec incidents/014, criterios 1 y 2). Cada consulta va en su propia sesión de psql,
// dentro de una transacción que termina en rollback: PREPARE, una ejecución para calentar la caché y RUNS ejecuciones
// medidas con EXPLAIN (ANALYZE, BUFFERS). Aquí solo hay SQL y lectura de resultados; quien ejecuta es explain.mjs.

export class ExplainError extends Error {}

// Una ejecución de calentamiento y tres medidas: la mediana de tres (criterio 2)
export const WARMUP_RUNS = 1
export const RUNS = 3
export const WRITE_ROWS = 10_000
export const MARKER = '--explain-run--'

const SCAN_NODES = ['Seq Scan', 'Index Scan', 'Index Only Scan', 'Bitmap Heap Scan']
const SORT_NODES = ['Sort', 'Incremental Sort']

// Columnas que se copian en la medición de escrituras: todas las de incidents salvo el id, que es identidad
const INCIDENT_COLUMNS = 'accuracy_meters, category_id, created_at, description, latitude, location_source, longitude, '
  + 'normalized_address, priority, reporter_id, status, title, updated_at'

/** Script de una consulta en un modo: siembra si la necesita, PREPARE y las ejecuciones separadas por una marca. */
export function measureSql(query, mode, sql, params, ctx) {
  const statement = 'q'
  const explain = `explain (analyze, buffers, format json) ${buildExecute(statement, params)};\n`
  const runs = Array.from({ length: WARMUP_RUNS + RUNS }, () => `\\echo ${MARKER}\n${explain}`).join('')
  return 'begin;\n'
    + (query.seed ? seedSql(ctx) : '')
    + `set local plan_cache_mode = ${PLAN_MODES[mode]};\n`
    + `${buildPrepare(statement, params, sql)}\n`
    + runs
    + 'rollback;\n'
}

/** Coste de escribir: inserta WRITE_ROWS copias de incidencias y lo deshace. Mide también el mantenimiento de índices. */
export function writesSql() {
  return 'begin;\n'
    + `\\echo ${MARKER}\n`
    + `explain (analyze, buffers, format json) insert into incidents (${INCIDENT_COLUMNS})\n`
    + `select ${INCIDENT_COLUMNS} from incidents order by id limit ${WRITE_ROWS};\n`
    + 'rollback;\n'
}

export const INDEX_SIZES_SQL = `select indexrelname, pg_relation_size(indexrelid) from pg_stat_user_indexes
where relname = 'incidents' order by indexrelname;
`

export const ENVIRONMENT_SQL = `select jsonb_build_object(
    'postgres', current_setting('server_version'),
    'shared_buffers', current_setting('shared_buffers'),
    'work_mem', current_setting('work_mem'),
    'random_page_cost', current_setting('random_page_cost'),
    'seed', (select seed from dataset_info),
    'size', (select size from dataset_info),
    'referenceDate', (select reference_date::text from dataset_info),
    'fingerprint', (select fingerprint from dataset_info))::text;
`

/** Los planes JSON de la salida de psql, uno por ejecución, en orden. */
export function parseRuns(output) {
  return output.split(MARKER).slice(1).map((chunk, index) => {
    try {
      return JSON.parse(chunk)[0]
    } catch {
      throw new ExplainError(`No se pudo leer el plan de la ejecución ${index + 1}`)
    }
  })
}

/** La mediana de una lista de números. */
export function median(values) {
  if (values.length === 0) throw new ExplainError('No hay ejecuciones medidas')
  const sorted = [...values].sort((a, b) => a - b)
  const middle = Math.floor(sorted.length / 2)
  return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2
}

/**
 * El percentil p (1 a 100) por el método del rango más cercano: se ordenan los valores de menor a mayor y se toma el que
 * está en la posición ceil(p / 100 * n), contando desde 1. Con 30 valores, el p95 es el 29.º. Es siempre una medida
 * real, no una interpolación.
 */
export function percentile(values, p) {
  if (values.length === 0) throw new ExplainError('No hay ejecuciones medidas')
  if (!(p > 0 && p <= 100)) throw new ExplainError(`Percentil no válido: ${p}`)
  const sorted = [...values].sort((a, b) => a - b)
  return sorted[Math.ceil(p / 100 * sorted.length) - 1]
}

function nodes(plan) {
  return [plan, ...(plan.Plans ?? []).flatMap(nodes)]
}

/** Lo que importa de un plan: los nodos de lectura (con su índice), si ordena aparte, las filas y los buffers. */
export function describePlan(run) {
  const all = nodes(run.Plan)
  return {
    scans: all.filter(node => SCAN_NODES.includes(node['Node Type']))
      .map(node => (node['Index Name'] ? `${node['Node Type']} (${node['Index Name']})` : node['Node Type'])),
    sort: all.some(node => SORT_NODES.includes(node['Node Type'])),
    rows: run.Plan['Actual Rows'],
    sharedHit: run.Plan['Shared Hit Blocks'] ?? 0,
    sharedRead: run.Plan['Shared Read Blocks'] ?? 0,
  }
}

const round = value => Math.round(value * 1000) / 1000

/** Resumen de las ejecuciones de una consulta: descarta el calentamiento y da la mediana de las medidas. */
export function summarize(runs) {
  if (runs.length !== WARMUP_RUNS + RUNS) {
    throw new ExplainError(`Se esperaban ${WARMUP_RUNS + RUNS} ejecuciones y hay ${runs.length}`)
  }
  const measured = runs.slice(WARMUP_RUNS)
  return {
    executionMs: round(median(measured.map(run => run['Execution Time']))),
    planningMs: round(median(measured.map(run => run['Planning Time']))),
    executionsMs: measured.map(run => round(run['Execution Time'])),
    ...describePlan(measured[0]),
    plan: measured[0].Plan,
  }
}

/** Tamaño de cada índice de incidents, de la salida "nombre|bytes" de INDEX_SIZES_SQL. */
export function parseIndexSizes(output) {
  return Object.fromEntries(output.split(/\r?\n/).filter(line => line.includes('|')).map(line => {
    const [name, bytes] = line.split('|')
    return [name, Number(bytes)]
  }))
}

/** La tabla Markdown de una medición: una fila por consulta y modo. */
export function markdown(report) {
  const { size, phase, environment, migrationMs, results, writes, indexSizes } = report
  const lines = [
    `# Planes de incidents: ${size} incidencias, ${phase}`,
    '',
    `- Script: ${report.script}. Medido el ${report.measuredAt}.`,
    `- Datos: semilla ${environment.seed}, fecha de referencia ${environment.referenceDate}, huella \`${environment.fingerprint}\`.`,
    `- PostgreSQL ${environment.postgres}: \`shared_buffers\` ${environment.shared_buffers}, \`work_mem\` ${environment.work_mem}, \`random_page_cost\` ${environment.random_page_cost}.`,
    `- Equipo: ${report.machine}.`,
    `- Mediana de ${RUNS} ejecuciones tras ${WARMUP_RUNS} de calentamiento.`,
  ]
  if (migrationMs !== undefined) lines.push(`- La migración de índices tardó ${(migrationMs / 1000).toFixed(1)} s.`)
  lines.push('', '| Consulta | Plan | Mediana (ms) | Planificación (ms) | Lectura | Sort aparte | Filas |', '|---|---|---:|---:|---|---|---:|')
  for (const result of results) {
    lines.push(`| ${result.id} | ${result.mode} | ${result.executionMs} | ${result.planningMs} | ${result.scans.join(', ')} | ${result.sort ? 'sí' : 'no'} | ${result.rows} |`)
  }
  if (writes) {
    lines.push('', `Escrituras: insertar ${WRITE_ROWS} incidencias tarda ${writes.executionMs} ms (se deshace).`)
  }
  if (indexSizes) {
    lines.push('', '| Índice de incidents | Tamaño (MB) |', '|---|---:|')
    for (const [name, bytes] of Object.entries(indexSizes)) lines.push(`| ${name} | ${(bytes / 1048576).toFixed(1)} |`)
  }
  return `${lines.join('\n')}\n`
}
