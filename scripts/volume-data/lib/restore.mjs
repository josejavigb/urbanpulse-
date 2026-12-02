import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { TEMPLATE_PREFIX, templateName } from './args.mjs'
import { setVariablesSql } from './psql.mjs'
import { SQL_DIR } from './template.mjs'

// Restaurar la base de trabajo desde la plantilla de un tamaño (spec incidents/010, criterio 5 y decisión 2): cada
// repetición de un experimento empieza desde los mismos datos. La copia la hace sql/restore.sql.

export class RestoreError extends Error {}

const SYSTEM_DATABASES = ['postgres', 'template0', 'template1']

/** Huella y recuentos de dataset_info de una base, para comparar la copia con su plantilla. */
async function datasetInfo(psql, database) {
  return (await psql.run(database, "select fingerprint || ' ' || table_counts::text from dataset_info;\n",
    { tuplesOnly: true })).trim()
}

/**
 * Reemplaza la base de trabajo configurada por una copia de urbanpulse_ref_<size>, comprueba que la copia tiene la misma
 * huella y los mismos recuentos que la plantilla, y devuelve cuánto ha tardado la copia, en milisegundos.
 */
export async function restore(size, { config, psql, log = () => {} }, { now = Date.now } = {}) {
  const template = templateName(size)
  const work = config.workDatabase
  if (work === template || work.startsWith(TEMPLATE_PREFIX) || SYSTEM_DATABASES.includes(work)) {
    throw new RestoreError(`restore solo reemplaza la base de trabajo, y "${work}" es una plantilla o una base del sistema`)
  }
  // dataset_info se rellena al final de la carga: sin fila, la generación no terminó. Se comprueba antes de copiar,
  // para que una plantilla a medias no deje la base de trabajo borrada
  const original = await datasetInfo(psql, template)
  if (original === '') {
    throw new RestoreError(`${template} está a medias (dataset_info vacía): vuelve a generarla con generate --size ${size}`)
  }
  // verified_at se rellena solo si verify termina sin reglas incumplidas: una plantilla sin verificar no se copia
  const verified = (await psql.run(template, 'select verified_at is not null from dataset_info;\n', { tuplesOnly: true })).trim()
  if (verified !== 't') {
    throw new RestoreError(`${template} no ha pasado verify: vuelve a generarla con generate --size ${size}`)
  }
  log(`Restaurando ${work} desde ${template}…`)
  const sql = setVariablesSql({ work_db: work, template_db: template }) + await readFile(join(SQL_DIR, 'restore.sql'), 'utf8')
  const started = now()
  try {
    await psql.run('postgres', sql)
  } catch (failure) {
    if (/being accessed by other users|tiene sesiones abiertas/.test(failure.message)) {
      throw new RestoreError(`${template} tiene sesiones abiertas: ciérralas (por ejemplo, un psql conectado a ella) y repite`)
    }
    throw failure
  }
  const elapsedMs = now() - started
  const copied = await datasetInfo(psql, work)
  if (copied !== original) {
    throw new RestoreError(`${work} no coincide con ${template} después de copiarla: ${copied} frente a ${original}`)
  }
  return elapsedMs
}
