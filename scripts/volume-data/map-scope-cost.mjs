#!/usr/bin/env node
// Coste del mapa del técnico en el peor caso (spec incidents/011, paso 6 del plan; deuda D-32 de incidents).
// Restaura la plantilla de un tamaño y elige el técnico con menos incidencias visibles en la caja de toda la ciudad.
// Después repite lo que hace findForMap para él: lee C2 por lotes de limit + 1 con el cursor del último de cada lote y
// filtra cada lote con una consulta equivalente a TechnicianIncidentAccess.visibleAmong, hasta reunir limit + 1
// visibles o agotar los candidatos. Cada lectura se mide con EXPLAIN (ANALYZE, BUFFERS): una vuelta de calentamiento y
// la mediana de tres. Escribe una tabla en Markdown en la salida estándar.
// Uso: node scripts/volume-data/map-scope-cost.mjs --size <N>
import { pathToFileURL } from 'node:url'
import { ArgsError, integer, MAX_SIZE, MIN_SIZE, parse, readConfig } from './lib/args.mjs'
import { MARKER, median, RUNS, WARMUP_RUNS } from './lib/explain.mjs'
import { createPsql, PsqlError } from './lib/psql.mjs'
import { buildExecute, buildPrepare, CITY_BOX, loadQuerySql, mapParams, OPEN_STATUSES } from './lib/queries.mjs'
import { restore, RestoreError } from './lib/restore.mjs'

// Los dos límites que interesan: el de por defecto del mapa (search/008) y el máximo
const LIMITS = [500, 1000]

const candidatesSql = `select id, priority_rank, created_at from incidents
  where latitude between ${CITY_BOX.latMin} and ${CITY_BOX.latMax}
    and longitude between ${CITY_BOX.lonMin} and ${CITY_BOX.lonMax}
    and status in (${OPEN_STATUSES.map(status => `'${status}'`).join(', ')})`

// El técnico con menos visibles entre los candidatos (el que más lotes recorre) y cuántas ve. La regla es la de
// la spec: asignación vigente en alguno de sus departamentos
const technicianSql = `with c as (${candidatesSql})
select u.id || '|' || count(a.incident_id) from users u
  left join user_departments ud on ud.user_id = u.id
  left join assignments a on a.department_id = ud.department_id and a.ended_at is null
    and a.incident_id in (select id from c)
  where u.role = 'TECHNICIAN'
  group by u.id order by count(a.incident_id), u.id limit 1;
`

// Los lotes en el orden del mapa, con el cursor del último del lote anterior y sus ids, como JSON (uno por línea)
function batchesSql(rows) {
  return `with c as (select id, priority_rank, created_at,
    row_number() over (order by priority_rank, created_at, id) - 1 as rn from (${candidatesSql}) all_candidates)
select json_build_object('cursor', (select json_build_object('rank', p.priority_rank, 'id', p.id,
      'createdAt', to_char(p.created_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
      from c p where p.rn = min(c.rn) - 1),
    'ids', array_agg(c.id order by c.rn))::text
  from c group by c.rn / ${rows} order by c.rn / ${rows};
`
}

// Equivalente a visibleAmong: los ids del lote con asignación vigente en alguno de los departamentos del técnico
const VISIBLE_SQL = `select a.incident_id from assignments a
  where a.ended_at is null and a.incident_id = any($1)
    and a.department_id in (select department_id from user_departments where user_id = $2)`

/** Cuántos lotes lee findForMap: hasta el que contiene la visible limit + 1, o todos. */
export function batchesRead(batches, visibleIds, limit) {
  let visible = 0
  for (let index = 0; index < batches.length; index++) {
    visible += batches[index].ids.filter(id => visibleIds.has(id)).length
    if (visible > limit) return index + 1
  }
  return batches.length
}

function roundScript(c2Sql, batches, technicianId) {
  const visibleParams = [{ type: 'bigint[]' }, { type: 'bigint' }]
  let script = `begin;\n${buildPrepare('q', mapParams(CITY_BOX, { rows: batches.rows }), c2Sql)}\n`
    + `${buildPrepare('v', visibleParams, VISIBLE_SQL)}\n`
  for (const batch of batches.read) {
    const params = mapParams(CITY_BOX, { rows: batches.rows, cursor: batch.cursor ?? undefined })
    script += `\\echo ${MARKER}\nexplain (analyze, buffers, format json) ${buildExecute('q', params)};\n`
    script += `\\echo ${MARKER}\nexplain (analyze, buffers, format json) execute v('{${batch.ids.join(',')}}', ${technicianId});\n`
  }
  return `${script}rollback;\n`
}

/** Restaura, elige el técnico y mide cada límite. Devuelve las filas de la tabla. */
export async function measure(size, { config, psql, log }) {
  const db = config.workDatabase
  await restore(size, { config, psql, log })
  await psql.run(db, 'analyze;\n')
  const [technicianId, visibleCount] = (await psql.run(db, technicianSql, { tuplesOnly: true })).trim().split('|').map(Number)
  const visibleIds = new Set((await psql.run(db, `select a.incident_id from assignments a
    join user_departments ud on ud.department_id = a.department_id and ud.user_id = ${technicianId}
    where a.ended_at is null;\n`, { tuplesOnly: true })).split('\n').filter(Boolean).map(Number))
  const c2Sql = await loadQuerySql('c2-map-candidates.sql')
  const rows = []
  for (const limit of LIMITS) {
    const all = (await psql.run(db, batchesSql(limit + 1), { tuplesOnly: true })).split('\n').filter(Boolean)
      .map(line => JSON.parse(line))
    const read = all.slice(0, batchesRead(all, visibleIds, limit))
    const script = roundScript(c2Sql, { rows: limit + 1, read }, technicianId)
    const totals = []
    for (let round = 0; round < WARMUP_RUNS + RUNS; round++) {
      log(`limit ${limit}, vuelta ${round + 1}…`)
      const runs = (await psql.run(db, script, { tuplesOnly: true })).split(MARKER).slice(1).map(chunk => JSON.parse(chunk)[0])
      const time = pick => runs.filter((_, index) => index % 2 === pick).reduce((sum, run) => sum + run['Execution Time'], 0)
      totals.push({ c2: time(0), visible: time(1), candidates: runs.filter((_, index) => index % 2 === 0)
        .reduce((sum, run) => sum + run.Plan['Actual Rows'], 0) })
    }
    const measured = totals.slice(WARMUP_RUNS)
    rows.push({
      limit, technicianId, visibleCount, candidates: all.reduce((sum, batch) => sum + batch.ids.length, 0),
      batches: read.length, rowsRead: measured[0].candidates,
      c2Ms: median(measured.map(total => total.c2)), visibleMs: median(measured.map(total => total.visible)),
    })
  }
  return rows
}

export function markdown(size, rows) {
  const ms = value => value.toFixed(1)
  return [
    `Tamaño ${size}. Técnico ${rows[0].technicianId}: ${rows[0].visibleCount} incidencias visibles entre ${rows[0].candidates} candidatos abiertos de la ciudad.`,
    '',
    '| limit | Lotes leídos | Filas leídas | C2, total (ms) | visibleAmong, total (ms) | Total (ms) |',
    '|---|---|---|---|---|---|',
    ...rows.map(row => `| ${row.limit} | ${row.batches} | ${row.rowsRead} | ${ms(row.c2Ms)} | ${ms(row.visibleMs)} | ${ms(row.c2Ms + row.visibleMs)} |`),
    '',
  ].join('\n')
}

export async function main(argv, { env = process.env, log = message => console.error(message) } = {}) {
  let size
  let config
  try {
    const { values } = parse(argv, { size: { type: 'string' } })
    size = integer('--size', values.size, MIN_SIZE, MAX_SIZE)
    config = readConfig(env)
  } catch (failure) {
    if (failure instanceof ArgsError) {
      log(failure.message)
      return 2
    }
    throw failure
  }
  try {
    const rows = await measure(size, { config, psql: createPsql(config), log })
    console.log(markdown(size, rows))
    return 0
  } catch (failure) {
    if (failure instanceof PsqlError || failure instanceof RestoreError) {
      log(failure.message)
      return 1
    }
    throw failure
  }
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exitCode = await main(process.argv.slice(2))
}
