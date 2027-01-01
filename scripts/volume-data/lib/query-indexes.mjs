import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { ROOT } from './template.mjs'

// Índices de las consultas de incidents (spec incidents/014) para medir sin ellos (experimento 4). Los nombres salen de
// la propia migración, no se escriben a mano: si la migración cambia, esto la sigue. El índice de reporter_created es de
// otra migración (V202610251239) y no se toca.

export const QUERY_INDEXES_MIGRATION = join(ROOT, 'src', 'main', 'resources', 'db', 'migration',
  'V202612051820__incidents_add_query_indexes.sql')

export class QueryIndexesError extends Error {}

const IDENTIFIER = /^[a-z_][a-z0-9_]*$/

/** Nombres de los índices que crea un SQL (create [unique] index <nombre> on …), sin contar los comentarios. */
export function indexNamesFrom(sql) {
  const code = sql.split(/\r?\n/).map(line => line.replace(/--.*$/, '')).join('\n')
  const names = [...code.matchAll(/create\s+(?:unique\s+)?index\s+(?:if\s+not\s+exists\s+)?([A-Za-z_][A-Za-z0-9_]*)\s+on\b/gi)]
    .map(match => match[1].toLowerCase())
  if (names.length === 0) throw new QueryIndexesError('El SQL no crea ningún índice: no hay nada que borrar')
  return [...new Set(names)]
}

/** Un DROP INDEX por nombre. Falla si algún nombre no es un identificador simple (no se escribe nada ajeno al SQL). */
export function dropIndexesSql(names) {
  for (const name of names) {
    if (!IDENTIFIER.test(name)) throw new QueryIndexesError(`Nombre de índice no válido: ${name}`)
  }
  return `${names.map(name => `drop index if exists ${name};`).join('\n')}\n`
}

/** Cuenta cuántos de esos índices existen. */
export function existingIndexesSql(names) {
  dropIndexesSql(names)
  return `select count(*) from pg_indexes where indexname in (${names.map(name => `'${name}'`).join(', ')});\n`
}

/** Los índices de la migración de la 014, leídos de ella. */
export async function queryIndexNames(readText = path => readFile(path, 'utf8')) {
  let sql
  try {
    sql = await readText(QUERY_INDEXES_MIGRATION)
  } catch {
    throw new QueryIndexesError(`No existe la migración de índices: ${QUERY_INDEXES_MIGRATION}`)
  }
  return indexNamesFrom(sql)
}

/** Lanza si alguno de los índices sigue en la base. */
export async function assertDropped(psql, database, names) {
  const existing = Number((await psql.run(database, existingIndexesSql(names), { tuplesOnly: true })).trim())
  if (existing !== 0) throw new QueryIndexesError(`Siguen en ${database} ${existing} de los ${names.length} índices que debían estar borrados`)
}

/** Borra los índices de la migración y comprueba que ya no están. Devuelve sus nombres. */
export async function dropQueryIndexes(psql, database, readText) {
  const names = await queryIndexNames(readText)
  await psql.run(database, dropIndexesSql(names))
  await assertDropped(psql, database, names)
  return names
}
