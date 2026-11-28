import { spawn } from 'node:child_process'

// Ejecuta SQL con psql dentro del contenedor de PostgreSQL de docker compose (spec incidents/010, decisión 9): no hace
// falta instalar psql ni añadir dependencias. El SQL entra por la entrada estándar, porque los ficheros del repositorio
// no están dentro del contenedor.

export class PsqlError extends Error {}

/**
 * Líneas \set de psql con las variables, para ponerlas delante del SQL. El valor va entre comillas simples, con las
 * comillas y las barras escapadas.
 */
export function setVariablesSql(variables) {
  return Object.entries(variables)
    .map(([name, value]) => `\\set ${name} '${String(value).replaceAll('\\', '\\\\').replaceAll("'", "\\'")}'\n`)
    .join('')
}

/** Argumentos de `docker` para ejecutar psql en el servicio, contra una base, con variables de psql. */
export function psqlArgs({ service, dbUser }, database, { variables = {}, tuplesOnly = false } = {}) {
  const args = ['compose', 'exec', '-T', service, 'psql', '-X', '-q', '-v', 'ON_ERROR_STOP=1', '-U', dbUser, '-d', database]
  if (tuplesOnly) args.push('-At')
  for (const [name, value] of Object.entries(variables)) args.push('-v', `${name}=${value}`)
  return args
}

/**
 * Crea un ejecutor de SQL para la configuración. run(database, sql, options) devuelve la salida de psql, o lanza
 * PsqlError con su mensaje de error. spawnImpl se puede sustituir en los tests.
 */
export function createPsql(config, { spawnImpl = spawn } = {}) {
  return {
    run(database, sql, options = {}) {
      return new Promise((resolve, reject) => {
        const child = spawnImpl('docker', psqlArgs(config, database, options), { stdio: ['pipe', 'pipe', 'pipe'] })
        let stdout = ''
        let stderr = ''
        child.stdout.on('data', chunk => { stdout += chunk })
        child.stderr.on('data', chunk => { stderr += chunk })
        child.on('error', error => reject(new PsqlError(`No se pudo ejecutar docker: ${error.message}`)))
        child.on('close', code => {
          if (code === 0) resolve(stdout)
          else reject(new PsqlError(stderr.trim() || `psql terminó con el código ${code}`))
        })
        // Si psql termina antes de leerlo todo (ON_ERROR_STOP), escribir da EPIPE: el error lo cuenta 'close'
        child.stdin.on('error', () => {})
        child.stdin.end(sql)
      })
    },
  }
}
