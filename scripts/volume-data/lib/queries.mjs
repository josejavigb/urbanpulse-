import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { SQL_DIR } from './template.mjs'

// Catálogo de consultas C1 a C5 que analiza explain.mjs (spec incidents/014, "Consultas que se analizan"). El SQL es el
// que genera Hibernate de verdad: sql/explain/*.sql, que IncidentQuerySqlCaptureTest compara con lo que genera la
// aplicación. Aquí van los tipos y los valores de los parámetros ($1, $2...), que los ficheros no llevan.

export const QUERIES_DIR = join(SQL_DIR, 'explain')

export class QueryError extends Error {}

const VARCHAR = 'varchar'
const BIGINT = 'bigint'
const INTEGER = 'integer'
const BOOLEAN = 'boolean'
const DOUBLE = 'double precision'
const TIMESTAMPTZ = 'timestamptz'

// Sin valor: lo que Hibernate envía en un filtro apagado (`$n = false or ...`)
const NO_ID = 0
const NO_TIMESTAMP = '1970-01-01T00:00:00.000Z'

const STAFF_STATUSES = ['REPORTED', 'VALIDATED', 'ASSIGNED']
export const OPEN_STATUSES = ['REPORTED', 'VALIDATED', 'ASSIGNED', 'IN_PROGRESS', 'REOPENED']
const STAFF_LIMIT = 21
const MAP_LIMIT = 501
const PAGE_LIMIT = 21
// Radio de DuplicateDetectionService.RADIUS_METERS y ventana de WINDOW_DAYS
const DUPLICATE_RADIUS_METERS = 100
const DUPLICATE_WINDOW_DAYS = 30
const METERS_PER_DEGREE = 111_320

// Centro de Málaga (el distrito Centro de lib/distribution.mjs). La caja del centro es lo que ve un móvil con el mapa
// ampliado; la de la ciudad cubre todos los distritos generados
const CENTER = { latitude: 36.7213, longitude: -4.4214 }
const CENTER_BOX = { latMin: 36.7113, latMax: 36.7313, lonMin: -4.4344, lonMax: -4.4084 }
export const CITY_BOX = { latMin: 36.6, latMax: 36.8, lonMin: -4.6, lonMax: -4.3 }

const p = (type, value) => ({ type, value })

/** Suma días a un instante ISO 8601 y lo devuelve en ISO 8601. */
export function addDays(iso, days) {
  return new Date(Date.parse(iso) + days * 86_400_000).toISOString()
}

// ---------------------------------------------------------------------------------------------------------------------
// Parámetros de cada familia de consultas. ctx es el contexto de la base (parseContext).
// ---------------------------------------------------------------------------------------------------------------------

/** Los 18 parámetros de C1: tres estados, cinco filtros opcionales (cada uno con su interruptor) y el límite. */
function staffParams({ category, from, to, priority, cursor }) {
  return [
    ...STAFF_STATUSES.map(status => p(VARCHAR, status)),
    p(BOOLEAN, category !== undefined), p(BIGINT, category ?? NO_ID),
    p(BOOLEAN, from !== undefined), p(TIMESTAMPTZ, from ?? NO_TIMESTAMP),
    p(BOOLEAN, to !== undefined), p(TIMESTAMPTZ, to ?? NO_TIMESTAMP),
    p(BOOLEAN, priority !== undefined), p(VARCHAR, priority ?? 'LOW'),
    p(BOOLEAN, cursor !== undefined),
    p(INTEGER, cursor?.rank ?? 0), p(INTEGER, cursor?.rank ?? 0),
    p(TIMESTAMPTZ, cursor?.createdAt ?? NO_TIMESTAMP), p(TIMESTAMPTZ, cursor?.createdAt ?? NO_TIMESTAMP),
    p(BIGINT, cursor?.id ?? NO_ID),
    p(BIGINT, STAFF_LIMIT),
  ]
}

/**
 * Los 26 parámetros de C2: caja, cinco estados abiertos, cinco filtros opcionales, el cursor del lote siguiente
 * (spec incidents/011; apagado en la primera lectura, la del operador) y el límite (limit + 1 filas: 501 por defecto).
 */
export function mapParams(box, { category, from, to, priority, excludedId, cursor, rows = MAP_LIMIT }) {
  return [
    p(DOUBLE, box.latMin), p(DOUBLE, box.latMax), p(DOUBLE, box.lonMin), p(DOUBLE, box.lonMax),
    ...OPEN_STATUSES.map(status => p(VARCHAR, status)),
    p(BOOLEAN, category !== undefined), p(BIGINT, category ?? NO_ID),
    p(BOOLEAN, from !== undefined), p(TIMESTAMPTZ, from ?? NO_TIMESTAMP),
    p(BOOLEAN, to !== undefined), p(TIMESTAMPTZ, to ?? NO_TIMESTAMP),
    p(BOOLEAN, priority !== undefined), p(VARCHAR, priority ?? 'LOW'),
    p(BOOLEAN, excludedId !== undefined), p(BIGINT, excludedId ?? NO_ID),
    p(BOOLEAN, cursor !== undefined),
    p(INTEGER, cursor?.rank ?? 0), p(INTEGER, cursor?.rank ?? 0),
    p(TIMESTAMPTZ, cursor?.createdAt ?? NO_TIMESTAMP), p(TIMESTAMPTZ, cursor?.createdAt ?? NO_TIMESTAMP),
    p(BIGINT, cursor?.id ?? NO_ID),
    p(BIGINT, rows),
  ]
}

/** Los 6 parámetros de C3: la propia incidencia, la ventana y la caja de 100 m alrededor de su posición. */
function duplicateParams(ctx) {
  const { id, latitude, longitude } = ctx.openIncident ?? { id: NO_ID, ...CENTER }
  const dLat = DUPLICATE_RADIUS_METERS / METERS_PER_DEGREE
  const dLon = dLat / Math.cos((latitude * Math.PI) / 180)
  return [
    p(BIGINT, id), p(TIMESTAMPTZ, addDays(ctx.referenceTs, -DUPLICATE_WINDOW_DAYS)),
    p(DOUBLE, latitude - dLat), p(DOUBLE, latitude + dLat), p(DOUBLE, longitude - dLon), p(DOUBLE, longitude + dLon),
  ]
}

/**
 * Parámetros de C4 (findCitizenReports): el ciudadano, el estado y la categoría si hay filtro, los cuatro del cursor si
 * es una página con cursor (la cota, el instante dos veces y el id) y el límite. Es el orden en que los genera Hibernate.
 */
function citizenParams(ctx, { status, category, cursor }) {
  const { reporter } = ctx
  const values = [p(BIGINT, reporter.id)]
  if (status) values.push(p(VARCHAR, reporter.status))
  if (category) values.push(p(BIGINT, reporter.categoryId))
  if (cursor) {
    const { createdAt, id } = reporter.cursor
    values.push(p(TIMESTAMPTZ, createdAt), p(TIMESTAMPTZ, createdAt), p(TIMESTAMPTZ, createdAt), p(BIGINT, id))
  }
  values.push(p(BIGINT, PAGE_LIMIT))
  return values
}

/** C5 va de uno en uno: la incidencia, el cursor si lo hay, y el límite. */
function attachmentParams(ctx, { cursor }) {
  const values = [p(BIGINT, ctx.c5IncidentId)]
  if (cursor) {
    const createdAt = addDays(ctx.referenceTs, -C5_CURSOR_DAYS_BACK)
    values.push(p(TIMESTAMPTZ, createdAt), p(TIMESTAMPTZ, createdAt), p(BIGINT, C5_CURSOR_ID))
  }
  values.push(p(BIGINT, PAGE_LIMIT))
  return values
}

const C5_CURSOR_DAYS_BACK = 40
const C5_CURSOR_ID = 1_000_000_000

// ---------------------------------------------------------------------------------------------------------------------
// El catálogo
// ---------------------------------------------------------------------------------------------------------------------

function citizenQuery(order, filters, cursor) {
  const name = filters.length === 0 ? 'none' : filters.join('-')
  const form = cursor ? 'cursor' : 'first'
  const status = filters.includes('status')
  const category = filters.includes('category')
  return {
    id: `c4-${order}-${name}-${form}`,
    group: 'C4',
    title: `Mis incidencias, orden ${order === 'desc' ? 'descendente' : 'ascendente'}, filtros: ${filters.length === 0 ? 'ninguno' : filters.join(' y ')}, ${cursor ? 'página con cursor' : 'primera página'}`,
    file: `c4-citizen-reports-${order}-${name}-${form}.sql`,
    // Subconjunto que se mide por defecto (--all mide las 16 formas)
    core: (order === 'desc' && ['none-first', 'none-cursor', 'status-first', 'status-category-first'].includes(`${name}-${form}`))
      || (order === 'asc' && ['none-first', 'status-first'].includes(`${name}-${form}`)),
    modes: ['custom'],
    params: ctx => citizenParams(ctx, { status, category, cursor }),
  }
}

const C4 = ['desc', 'asc'].flatMap(order =>
  [[], ['status'], ['category'], ['status', 'category']].flatMap(filters =>
    [false, true].map(cursor => citizenQuery(order, filters, cursor))))

function c5Query(table, cursor) {
  return {
    id: `c5-${table}-${cursor ? 'cursor' : 'first'}`,
    group: 'C5',
    title: `${table === 'attachments' ? 'Adjuntos' : 'Comentarios'} de una incidencia, ${cursor ? 'página con cursor' : 'primera página'}`,
    file: `c5-${table}-${cursor ? 'cursor' : 'first'}.sql`,
    core: true,
    modes: ['custom'],
    // Las dos tablas están vacías en la carga (README, "Límites"): se siembran dentro de la transacción de la medición
    seed: true,
    params: ctx => attachmentParams(ctx, { cursor }),
  }
}

export const QUERIES = Object.freeze([
  {
    id: 'c1-staff-first', group: 'C1', title: 'Bandeja del personal, primera página, sin filtros', file: 'c1-staff-candidates.sql',
    core: true, modes: ['custom', 'generic'], params: () => staffParams({}),
  },
  {
    id: 'c1-staff-filtered', group: 'C1', title: 'Bandeja del personal, primera página, con categoría, prioridad y 30 días',
    file: 'c1-staff-candidates.sql', core: true, modes: ['custom', 'generic'],
    params: ctx => staffParams({
      category: ctx.categoryId, priority: 'HIGH', from: addDays(ctx.referenceTs, -30), to: ctx.referenceTs,
    }),
  },
  {
    id: 'c1-staff-cursor', group: 'C1', title: 'Bandeja del personal, página con cursor', file: 'c1-staff-candidates.sql',
    core: true, modes: ['custom', 'generic'],
    params: ctx => staffParams({ cursor: { rank: 1, createdAt: addDays(ctx.referenceTs, -90), id: NO_ID } }),
  },
  {
    id: 'c2-map-center', group: 'C2', title: 'Mapa, caja del centro, sin filtros', file: 'c2-map-candidates.sql',
    core: true, modes: ['custom', 'generic'], params: () => mapParams(CENTER_BOX, {}),
  },
  {
    id: 'c2-map-city', group: 'C2', title: 'Mapa, caja de toda la ciudad, sin filtros', file: 'c2-map-candidates.sql',
    core: true, modes: ['custom', 'generic'], params: () => mapParams(CITY_BOX, {}),
  },
  {
    id: 'c2-map-center-filtered', group: 'C2', title: 'Mapa, caja del centro, con categoría, 30 días, prioridad y una incidencia excluida',
    file: 'c2-map-candidates.sql', core: true, modes: ['custom', 'generic'],
    params: ctx => mapParams(CENTER_BOX, {
      category: ctx.categoryId, from: addDays(ctx.referenceTs, -30), priority: 'HIGH', excludedId: ctx.c5IncidentId,
    }),
  },
  {
    id: 'c3-open-in-bounding-box', group: 'C3', title: 'Candidatos a duplicado: caja de 100 m, abiertas, últimos 30 días',
    file: 'c3-open-in-bounding-box.sql', core: true, modes: ['custom'], params: duplicateParams,
  },
  ...C4,
  c5Query('attachments', false),
  c5Query('attachments', true),
  c5Query('comments', false),
  c5Query('comments', true),
])

/** Las consultas que se miden: las de siempre y, con all, también todas las formas de C4. */
export function selectQueries({ all = false } = {}) {
  return QUERIES.filter(query => all || query.core)
}

/** Modos de ejecución: plan personalizado (como las primeras ejecuciones de la aplicación) o genérico forzado. */
export const PLAN_MODES = Object.freeze({
  custom: 'force_custom_plan',
  generic: 'force_generic_plan',
})

// ---------------------------------------------------------------------------------------------------------------------
// SQL: PREPARE, EXECUTE, contexto y siembra
// ---------------------------------------------------------------------------------------------------------------------

/** El SQL de un fichero de sql/explain, sin el salto de línea del final. */
export async function loadQuerySql(file, dir = QUERIES_DIR) {
  return (await readFile(join(dir, file), 'utf8')).replace(/\r?\n$/, '')
}

/** Cuántos parámetros tiene el SQL ($1...$n). Lanza QueryError si alguno de los n falta. */
export function countParameters(sql) {
  const numbers = new Set([...sql.matchAll(/\$(\d+)/g)].map(match => Number(match[1])))
  const max = Math.max(0, ...numbers)
  for (let n = 1; n <= max; n++) {
    if (!numbers.has(n)) throw new QueryError(`Al SQL le falta el parámetro $${n} (tiene hasta $${max})`)
  }
  return max
}

/** Un valor como literal de SQL: las cadenas entre comillas simples (con las comillas duplicadas). */
export function sqlLiteral(value) {
  if (value === null || value === undefined) return 'null'
  if (typeof value === 'boolean') return value ? 'true' : 'false'
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) throw new QueryError(`Parámetro numérico no válido: ${value}`)
    return String(value)
  }
  return `'${String(value).replaceAll("'", "''")}'`
}

/** PREPARE de una consulta con los tipos de sus parámetros. */
export function buildPrepare(name, params, sql) {
  const types = params.map(param => param.type).join(', ')
  return `prepare ${name} (${types}) as\n${sql};`
}

/** EXECUTE con los valores de los parámetros, que PostgreSQL convierte a los tipos del PREPARE. */
export function buildExecute(name, params) {
  return `execute ${name}(${params.map(param => sqlLiteral(param.value)).join(', ')})`
}

/**
 * Consulta que lee de la base restaurada lo que necesitan los parámetros: la fecha de referencia, la categoría más
 * usada, el ciudadano con más reportes (con su estado y su categoría más frecuentes y la incidencia de en medio, como
 * cursor de una página profunda), una incidencia abierta reciente (la que llegaría a la detección de duplicados) y la
 * primera incidencia (la de C5). Todo con desempates por id: dos lecturas dan lo mismo. Devuelve una sola fila de JSON.
 */
export const CONTEXT_SQL = `-- explain:context
set timezone = 'UTC';
with ref as (select (reference_date::timestamp at time zone 'UTC') as ts from dataset_info),
     top_category as (select category_id from incidents group by category_id order by count(*) desc, category_id limit 1),
     top_reporter as (select reporter_id as id, count(*) as n from incidents group by reporter_id order by n desc, reporter_id limit 1),
     reporter_status as (select status from incidents where reporter_id = (select id from top_reporter)
                         group by status order by count(*) desc, status limit 1),
     reporter_category as (select category_id from incidents where reporter_id = (select id from top_reporter)
                           group by category_id order by count(*) desc, category_id limit 1),
     reporter_cursor as (select created_at, id from incidents where reporter_id = (select id from top_reporter)
                         order by created_at, id offset (select n / 2 from top_reporter) limit 1),
     open_incident as (select id, latitude, longitude from incidents
                       where status not in ('RESOLVED', 'CLOSED', 'REJECTED')
                         and created_at >= (select ts from ref) - interval '${DUPLICATE_WINDOW_DAYS} days'
                       order by created_at desc, id limit 1)
select jsonb_build_object(
    'referenceTs', to_char((select ts from ref), 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
    'categoryId', (select category_id from top_category),
    'reporter', jsonb_build_object(
        'id', (select id from top_reporter),
        'count', (select n from top_reporter),
        'status', (select status from reporter_status),
        'categoryId', (select category_id from reporter_category),
        'cursor', (select jsonb_build_object('createdAt', to_char(created_at, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'), 'id', id)
                   from reporter_cursor)),
    'openIncident', (select to_jsonb(o) from open_incident o),
    'c5IncidentId', (select min(id) from incidents))::text;
`

/** Lee la fila de CONTEXT_SQL. Lanza QueryError si la base no tiene incidencias o está incompleta. */
export function parseContext(output) {
  const line = output.split(/\r?\n/).find(text => text.trim() !== '')
  let context
  try {
    context = JSON.parse(line)
  } catch {
    throw new QueryError(`No se pudo leer el contexto de la base: "${line ?? ''}"`)
  }
  const { reporter } = context
  if (!context.referenceTs || context.categoryId == null || context.c5IncidentId == null || !reporter
    || reporter.id == null || !reporter.status || reporter.categoryId == null || !reporter.cursor) {
    throw new QueryError('La base restaurada no tiene incidencias o le faltan datos para fijar los parámetros')
  }
  return context
}

/**
 * Siembra de C5: attachments y comments están vacías en la carga, y sin filas el plan no dice nada del índice. Se
 * insertan dentro de la transacción de la medición (que termina en rollback): 2.000 filas en la incidencia de C5 y 20
 * en cada una de las 5.000 primeras, y se analizan las tablas.
 */
export function seedSql(ctx) {
  const target = Number(ctx.c5IncidentId)
  if (!Number.isInteger(target)) throw new QueryError(`Incidencia de C5 no válida: ${ctx.c5IncidentId}`)
  const ref = `(select reference_date::timestamp at time zone 'UTC' from dataset_info)`
  return `insert into attachments (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256, created_at)
select ${target}, 1, 'seed-' || ${target} || '-' || g, 'image/jpeg', 1000, repeat('a', 64), ${ref} - g * interval '1 hour'
from generate_series(1, 2000) g;
insert into attachments (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256, created_at)
select i.id, 1, 'bulk-' || i.id || '-' || g, 'image/jpeg', 1000, repeat('a', 64), ${ref} - ((i.id * 7 + g) % 8000) * interval '1 hour'
from (select id from incidents order by id limit 5000) i cross join generate_series(1, 20) g;
insert into comments (incident_id, author_id, body, created_at)
select ${target}, 1, 'seed ' || g, ${ref} - g * interval '1 hour'
from generate_series(1, 2000) g;
insert into comments (incident_id, author_id, body, created_at)
select i.id, 1, 'seed ' || g, ${ref} - ((i.id * 7 + g) % 8000) * interval '1 hour'
from (select id from incidents order by id limit 5000) i cross join generate_series(1, 20) g;
analyze attachments;
analyze comments;
`
}
