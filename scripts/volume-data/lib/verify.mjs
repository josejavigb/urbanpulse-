import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { SQL_DIR } from './template.mjs'

// Reglas del dominio de una base generada (spec incidents/010, criterio 3) y marca de plantilla verificada.

/**
 * Ejecuta las comprobaciones de las reglas del dominio (sql/verify.sql) y dice cuáles se incumplen. Devuelve true si
 * alguna se incumple.
 */
export async function verify(database, { psql, log, error }) {
  log(`Comprobando las reglas del dominio en ${database}…`)
  const output = await psql.run(database, await readFile(join(SQL_DIR, 'verify.sql'), 'utf8'), { tuplesOnly: true })
  let failed = false
  for (const line of output.split(/\r?\n/).filter(Boolean)) {
    const [rule, name, rows, examples] = line.split('|')
    if (rows === '0') {
      log(`  ✔ ${rule}. ${name}`)
    } else {
      failed = true
      error(`  ✖ ${rule}. ${name}: ${rows} filas la incumplen (${examples}${Number(rows) > 5 ? ', …' : ''})`)
    }
  }
  return failed
}

/**
 * Final de generate: ejecuta verify en la plantilla y, si no se incumple ninguna regla, la marca como verificada
 * (dataset_info.verified_at). restore solo copia plantillas verificadas. Devuelve true si alguna regla se incumple.
 */
export async function verifyTemplate(template, context) {
  const failed = await verify(template, context)
  if (!failed) await context.psql.run(template, 'update dataset_info set verified_at = now();\n')
  return failed
}
