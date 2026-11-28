#!/usr/bin/env node
// Carga de datos por SQL para los experimentos de volumen y la demo (spec incidents/010). Genera los datos con SQL de
// PostgreSQL y semilla fija, los guarda en una base plantilla y la copia en la base de trabajo antes de cada repetición.
// Uso y parámetros: node scripts/volume-data/volume.mjs --help, o scripts/volume-data/README.md.
import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { ArgsError, HELP, readArgs, readConfig } from './lib/args.mjs'
import { createPsql, PsqlError } from './lib/psql.mjs'
import { restore, RestoreError } from './lib/restore.mjs'
import { BackendError, createTemplate, loadSql, SQL_DIR } from './lib/template.mjs'

const COMMANDS = {
  async generate(args, context) {
    const started = Date.now()
    const template = await createTemplate(args.size, context)
    context.log(`Esquema listo en ${seconds(Date.now() - started)} s. Cargando ${args.size} incidencias (semilla ${args.seed}, referencia ${args.referenceDate})…`)
    const loading = Date.now()
    await context.psql.run(template, await loadSql(args))
    context.log(`Datos cargados en ${seconds(Date.now() - loading)} s`)
    const failed = await verify(template, context)
    context.log(`${template} creada en ${seconds(Date.now() - started)} s`)
    return failed ? 1 : 0
  },

  async restore(args, context) {
    const elapsedMs = await restore(args.size, context)
    context.log(`${context.config.workDatabase} restaurada en ${seconds(elapsedMs)} s, con la misma huella y los mismos recuentos que la plantilla`)
    return 0
  },

  async verify(args, context) {
    return (await verify(args.database ?? context.config.workDatabase, context)) ? 1 : 0
  },
}

/**
 * Ejecuta las comprobaciones de las reglas del dominio (sql/verify.sql) y dice cuáles se incumplen. Devuelve true si
 * alguna se incumple.
 */
async function verify(database, { psql, log, error }) {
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

function seconds(ms) {
  return (ms / 1000).toFixed(1)
}

/** Ejecuta una orden y devuelve el código de salida: 0 bien, 1 si falla, 2 con parámetros no válidos. */
export async function main(argv, { env = process.env, log = console.log, error = console.error, commands = COMMANDS } = {}) {
  let args
  let config
  try {
    args = readArgs(argv)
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
  try {
    return await commands[args.command](args, { config, psql: createPsql(config), log, error })
  } catch (failure) {
    if (failure instanceof PsqlError) {
      error(`Error de PostgreSQL: ${failure.message}`)
      return 1
    }
    if (failure instanceof BackendError || failure instanceof RestoreError) {
      error(failure.message)
      return 1
    }
    throw failure
  }
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exitCode = await main(process.argv.slice(2))
}
