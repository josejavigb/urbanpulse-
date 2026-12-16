#!/usr/bin/env node
// Coste de TechnicianIncidentAccess.visibleAmong con un lote de 1.001 ids (spec incidents/011, pregunta abierta 2 y D-32).
// visibleAmong hace dos lecturas: los departamentos activos del técnico (UserDirectory.departmentIdsOf) y las
// asignaciones vigentes del lote en esos departamentos (AssignmentRepository.findActiveIncidentIdsIn). Mide las dos con el
// SQL que genera Hibernate de verdad (sql/visible-among/*.sql, que AssignmentQuerySqlCaptureTest compara con la
// aplicación), con la lista de ids expandida a 1.001 parámetros. Restaura la plantilla de un tamaño y mide dos lotes del
// técnico con más incidencias asignadas: uno con todos los ids visibles y otro con solo FEW_VISIBLE. Cada caso se ejecuta
// con EXPLAIN (ANALYZE, BUFFERS), con plan personalizado y con plan genérico: WARMUP descartadas y MEASURED medidas.
// Escribe una tabla en Markdown en la salida estándar.
// Uso: node scripts/volume-data/visible-among-cost.mjs --size <N> [--batch <ids>] [--raw]
// --batch es el tamaño del lote: 1001 (limit = 1000, el máximo) por defecto, o 501 para el limit = 500 por defecto del mapa.
import { pathToFileURL } from 'node:url'
import { join } from 'node:path'
import { machine } from './explain.mjs'
import { ArgsError, integer, MAX_SIZE, MIN_SIZE, parse, readConfig } from './lib/args.mjs'
import { ENVIRONMENT_SQL, ExplainError, MARKER, median, parseRuns, percentile } from './lib/explain.mjs'
import { createPsql, PsqlError } from './lib/psql.mjs'
import { buildExecute, buildPrepare, loadQuerySql, PLAN_MODES } from './lib/queries.mjs'
import { restore, RestoreError } from './lib/restore.mjs'
import { SQL_DIR } from './lib/template.mjs'

export class VisibleAmongError extends Error {}

export const SQL_FILES_DIR = join(SQL_DIR, 'visible-among')
// Un lote del mapa: limit + 1 con limit = 1000 (TechnicianIncidentAccess.MAX_IDS_PER_CALL)
export const BATCH = 1001
export const FEW_VISIBLE = 5
export const WARMUP = 2
export const MEASURED = 30
const TECHNICIAN_ROLE = 'TECHNICIAN'

// El técnico con más asignaciones vigentes en sus departamentos activos: el que más ve, para poder llenar el lote
export const technicianSql = `select u.id from users u
  join user_departments ud on ud.user_id = u.id
  join departments d on d.id = ud.department_id and d.active
  join assignments a on a.department_id = ud.department_id and a.ended_at is null
  where u.role = '${TECHNICIAN_ROLE}' group by u.id order by count(*) desc, u.id limit 1;
`

export const departmentsSql = technicianId => `select ud.department_id from user_departments ud
  join departments d on d.id = ud.department_id and d.active
  where ud.user_id = ${Number(technicianId)} order by 1;
`

// Ids con asignación vigente dentro (inside) o fuera de los departamentos, repartidos por md5 para que no vayan
// seguidos en el índice, como no lo están los de un lote del mapa (que se ordena por prioridad y fecha)
export const assignedIdsSql = (departments, { inside, limit }) => `select a.incident_id from assignments a
  where a.ended_at is null and a.department_id ${inside ? 'in' : 'not in'} (${departments.map(Number).join(',')})
  order by md5(a.incident_id::text) limit ${Number(limit)};
`

/**
 * Sustituye cada `in ($n)` del SQL de Hibernate por una lista de tantos parámetros como indica sizes, en orden, con la
 * misma forma que genera Hibernate para una colección de ese tamaño: `in ($1,$2,$3)`, sin relleno. Devuelve el SQL y el
 * número de parámetros.
 */
export function expandInLists(sql, sizes) {
  let next = 1
  let list = 0
  const expanded = sql.replace(/ in \(\$\d+\)/g, () => {
    const size = sizes[list++]
    if (!Number.isInteger(size) || size < 1) throw new VisibleAmongError(`Tamaño de lista no válido: ${size}`)
    const params = Array.from({ length: size }, (_, index) => `$${next + index}`)
    next += size
    return ` in (${params.join(',')})`
  })
  if (list !== sizes.length) {
    throw new VisibleAmongError(`El SQL tiene ${list} listas in ($n) y se dieron ${sizes.length} tamaños`)
  }
  return { sql: expanded, parameters: next - 1 }
}

const bigint = value => ({ type: 'bigint', value })

function repeatedExplain(statement, params) {
  const explain = `explain (analyze, buffers, format json) ${buildExecute(statement, params)};\n`
  return Array.from({ length: WARMUP + MEASURED }, () => `\\echo ${MARKER}\n${explain}`).join('')
}

/** Script de una sesión: PREPARE del SQL real con los ids y los departamentos, y WARMUP + MEASURED ejecuciones. */
export function visibleAmongScript(sql, ids, departments, mode) {
  const { sql: expanded } = expandInLists(sql, [ids.length, departments.length])
  const params = [...ids, ...departments].map(bigint)
  return 'begin;\n'
    + `set local plan_cache_mode = ${PLAN_MODES[mode]};\n`
    + `${buildPrepare('q', params, expanded)}\n`
    + repeatedExplain('q', params)
    + 'rollback;\n'
}

/** Lo mismo para departmentIdsOf: el técnico y el rol son los dos parámetros del SQL de Hibernate. */
export function departmentsScript(sql, technicianId, mode) {
  const params = [bigint(technicianId), { type: 'varchar', value: TECHNICIAN_ROLE }]
  return 'begin;\n'
    + `set local plan_cache_mode = ${PLAN_MODES[mode]};\n`
    + `${buildPrepare('q', params, sql)}\n`
    + repeatedExplain('q', params)
    + 'rollback;\n'
}

function scanNodes(plan) {
  const own = /Scan$/.test(plan['Node Type'])
    ? [plan['Index Name'] ? `${plan['Node Type']} (${plan['Index Name']})` : plan['Node Type']]
    : []
  return [...own, ...(plan.Plans ?? []).flatMap(scanNodes)]
}

const round = value => Math.round(value * 1000) / 1000

/**
 * Resumen de una sesión: descarta las WARMUP primeras ejecuciones y, de las MEASURED siguientes, guarda el tiempo de
 * ejecución, el de planificación y su suma, con la mediana y el p95 de cada uno.
 */
export function summarizeRuns(runs) {
  if (runs.length !== WARMUP + MEASURED) {
    throw new ExplainError(`Se esperaban ${WARMUP + MEASURED} ejecuciones y hay ${runs.length}`)
  }
  const measured = runs.slice(WARMUP)
  const executionMs = measured.map(run => round(run['Execution Time']))
  const planningMs = measured.map(run => round(run['Planning Time']))
  const totalMs = executionMs.map((value, index) => round(value + planningMs[index]))
  return { scans: scanNodes(measured[0].Plan), rows: measured[0].Plan['Actual Rows'], executionMs, planningMs, totalMs, ...statistics(executionMs, planningMs, totalMs) }
}

function statistics(executionMs, planningMs, totalMs) {
  return {
    executionMedian: round(median(executionMs)), executionP95: percentile(executionMs, 95),
    planningMedian: round(median(planningMs)), planningP95: percentile(planningMs, 95),
    totalMedian: round(median(totalMs)), totalP95: percentile(totalMs, 95),
  }
}

/** La suma, ejecución a ejecución, de dos series del mismo número de medidas: visibleAmong entero es sus dos lecturas. */
export function addSeries(first, second) {
  if (first.length !== second.length) throw new VisibleAmongError('Las dos series no tienen las mismas medidas')
  return first.map((value, index) => round(value + second[index]))
}

/** Lo que mide visibleAmong entero: las dos lecturas sumadas ejecución a ejecución. */
export function combine(visible, departments) {
  const totalMs = addSeries(visible.totalMs, departments.totalMs)
  return { totalMs, totalMedian: round(median(totalMs)), totalP95: percentile(totalMs, 95) }
}

/** Restaura, elige el técnico y los lotes, y mide cada caso en cada modo de plan. */
export async function measure(size, { config, psql, log, batch = BATCH, sqlDir = SQL_FILES_DIR, now = Date.now }) {
  const db = config.workDatabase
  await restore(size, { config, psql, log })
  await psql.run(db, 'analyze;\n')
  const technicianId = Number((await psql.run(db, technicianSql, { tuplesOnly: true })).trim())
  if (!Number.isInteger(technicianId) || technicianId < 1) throw new VisibleAmongError('No hay ningún técnico con incidencias asignadas')
  const departments = (await psql.run(db, departmentsSql(technicianId), { tuplesOnly: true })).split('\n').filter(Boolean).map(Number)
  const ids = async (limit, inside) => (await psql.run(db, assignedIdsSql(departments, { inside, limit }), { tuplesOnly: true }))
    .split('\n').filter(Boolean).map(Number)
  const allVisible = await ids(batch, true)
  if (allVisible.length < batch) {
    throw new VisibleAmongError(`El técnico ${technicianId} solo tiene ${allVisible.length} incidencias asignadas y hacen falta ${batch}: usa un tamaño mayor`)
  }
  const fewVisible = [...(await ids(FEW_VISIBLE, true)), ...(await ids(batch - FEW_VISIBLE, false))]
  if (fewVisible.length !== batch) throw new VisibleAmongError(`No hay ${batch - FEW_VISIBLE} incidencias asignadas a otros departamentos`)

  const visibleSql = await loadQuerySql('v1-visible-among-assignments.sql', sqlDir)
  const departmentsQuery = await loadQuerySql('v2-department-ids-of.sql', sqlDir)
  const environment = JSON.parse((await psql.run(db, ENVIRONMENT_SQL, { tuplesOnly: true })).trim())
  const cases = [
    { id: 'todos-visibles', title: `${batch} ids, todos del técnico`, ids: allVisible },
    { id: 'pocos-visibles', title: `${batch} ids, ${FEW_VISIBLE} del técnico`, ids: fewVisible },
  ]
  const results = []
  for (const mode of Object.keys(PLAN_MODES)) {
    log(`departmentIdsOf (${mode})…`)
    const departmentsRun = summarizeRuns(parseRuns(await psql.run(db, departmentsScript(departmentsQuery, technicianId, mode), { tuplesOnly: true })))
    for (const item of cases) {
      log(`${item.id} (${mode})…`)
      const visible = summarizeRuns(parseRuns(await psql.run(db, visibleAmongScript(visibleSql, item.ids, departments, mode), { tuplesOnly: true })))
      results.push({ case: item.id, title: item.title, mode, visible, departments: departmentsRun, whole: combine(visible, departmentsRun) })
    }
  }
  return { size, batch, measuredAt: new Date(now()).toISOString(), technicianId, departments, environment, machine: machine(), results }
}

const ms = value => value.toFixed(3)

/** La tabla Markdown. Con raw, añade las medidas ordenadas de cada serie para poder repetir los cálculos a mano. */
export function markdown(report, { raw = false } = {}) {
  const { size, batch, technicianId, departments, environment, results } = report
  const lines = [
    `# Coste de visibleAmong con ${batch} ids: ${size} incidencias`,
    '',
    `- Medido el ${report.measuredAt} con \`node scripts/volume-data/visible-among-cost.mjs --size ${size}${batch === BATCH ? '' : ` --batch ${batch}`} --raw\`.`,
    `- Datos: semilla ${environment.seed}, fecha de referencia ${environment.referenceDate}, huella \`${environment.fingerprint}\`.`,
    `- PostgreSQL ${environment.postgres}: \`shared_buffers\` ${environment.shared_buffers}, \`work_mem\` ${environment.work_mem}, \`random_page_cost\` ${environment.random_page_cost}.`,
    `- Equipo: ${report.machine}.`,
    `- Técnico ${technicianId}, con los departamentos ${departments.join(', ')}.`,
    `- ${WARMUP} ejecuciones de calentamiento descartadas y ${MEASURED} medidas por caso y plan. Mediana y p95 (rango más cercano) en ms, sobre ejecución más planificación.`,
    '',
    '## findActiveIncidentIdsIn (las asignaciones vigentes del lote)',
    '',
    '| Caso | Plan | Lectura | Filas | Ejecución med. | Ejecución p95 | Planificación med. | Planificación p95 | Total med. | Total p95 |',
    '|---|---|---|---:|---:|---:|---:|---:|---:|---:|',
    ...results.map(r => `| ${r.title} | ${r.mode} | ${r.visible.scans.join(', ')} | ${r.visible.rows} | ${ms(r.visible.executionMedian)} | ${ms(r.visible.executionP95)} | ${ms(r.visible.planningMedian)} | ${ms(r.visible.planningP95)} | ${ms(r.visible.totalMedian)} | ${ms(r.visible.totalP95)} |`),
    '',
    '## departmentIdsOf (los departamentos del técnico)',
    '',
    '| Plan | Lectura | Filas | Total med. | Total p95 |',
    '|---|---|---:|---:|---:|',
    ...[...new Map(results.map(r => [r.mode, r])).values()].map(r => `| ${r.mode} | ${r.departments.scans.join(', ')} | ${r.departments.rows} | ${ms(r.departments.totalMedian)} | ${ms(r.departments.totalP95)} |`),
    '',
    '## visibleAmong entero (las dos lecturas, sumadas ejecución a ejecución)',
    '',
    '| Caso | Plan | Total med. | Total p95 |',
    '|---|---|---:|---:|',
    ...results.map(r => `| ${r.title} | ${r.mode} | ${ms(r.whole.totalMedian)} | ${ms(r.whole.totalP95)} |`),
    '',
  ]
  if (raw) {
    lines.push('## Medidas ordenadas (ms, ejecución más planificación)', '')
    for (const r of results) {
      lines.push(`- ${r.case} (${r.mode}), findActiveIncidentIdsIn: ${[...r.visible.totalMs].sort((a, b) => a - b).join(' ')}`)
      lines.push(`- ${r.case} (${r.mode}), departmentIdsOf: ${[...r.departments.totalMs].sort((a, b) => a - b).join(' ')}`)
      lines.push(`- ${r.case} (${r.mode}), visibleAmong entero: ${[...r.whole.totalMs].sort((a, b) => a - b).join(' ')}`)
    }
    lines.push('')
  }
  return lines.join('\n')
}

export async function main(argv, { env = process.env, log = message => console.error(message), out = console.log } = {}) {
  let size
  let batch
  let config
  let raw
  try {
    const { values } = parse(argv, { size: { type: 'string' }, batch: { type: 'string' }, raw: { type: 'boolean' } })
    size = integer('--size', values.size, MIN_SIZE, MAX_SIZE)
    batch = values.batch === undefined ? BATCH : integer('--batch', values.batch, FEW_VISIBLE + 1, BATCH)
    raw = values.raw === true
    config = readConfig(env)
  } catch (failure) {
    if (failure instanceof ArgsError) {
      log(failure.message)
      return 2
    }
    throw failure
  }
  try {
    const report = await measure(size, { config, psql: createPsql(config), log, batch })
    out(markdown(report, { raw }))
    return 0
  } catch (failure) {
    if (failure instanceof PsqlError || failure instanceof RestoreError || failure instanceof VisibleAmongError
      || failure instanceof ExplainError) {
      log(failure.message)
      return 1
    }
    throw failure
  }
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exitCode = await main(process.argv.slice(2))
}
