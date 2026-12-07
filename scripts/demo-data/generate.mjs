#!/usr/bin/env node
// Datos sintéticos para la demo de UrbanPulse (spec identity/010). Llama a la API como lo haría la gente, así que pasa
// por las reglas de cada bloque y genera solos los avisos, la auditoría, el contexto urbano y los candidatos a duplicado.
// Uso y parámetros: node scripts/demo-data/generate.mjs --help, o scripts/demo-data/README.md.
import { pathToFileURL } from 'node:url'
import { ArgsError, HELP, readArgs } from './lib/args.mjs'
import { ApiError, createApi } from './lib/api.mjs'
import { buildCitizens, buildPlan, DEMO_PASSWORD, FINAL_STATUS_SHARE } from './lib/plan.mjs'
import { forEachConcurrently, runPlans } from './lib/runner.mjs'

// El personal del perfil dev: el de ejemplo y el de la demo (src/main/resources/db/seed/afterMigrate.sql)
const DEV_PASSWORD = 'urbanpulse-dev'
const OPERATORS = ['operador', 'operador2', 'operador3', 'operador4'].map(name => `${name}@urbanpulse.dev`)
const TECHNICIANS = ['tecnico', ...Array.from({ length: 8 }, (_, i) => `tecnico${i + 2}`)].map(name => `${name}@urbanpulse.dev`)

/** Ejecuta el script y devuelve el código de salida: 0 bien, 1 con errores o sin backend, 2 con parámetros no válidos. */
export async function main(argv, { log = console.log, error = console.error, fetchImpl = fetch } = {}) {
  let args
  try {
    args = readArgs(argv)
  } catch (failure) {
    if (failure instanceof ArgsError) {
      error(`${failure.message}\n\n${HELP}`)
      return 2
    }
    throw failure
  }
  if (args.help) {
    log(HELP)
    return 0
  }

  const api = createApi(args.baseUrl, fetchImpl)
  const started = Date.now()

  let categories
  try {
    categories = await api.activeCategories()
  } catch (failure) {
    error(failure instanceof ApiError && failure.code === 'NETWORK_ERROR'
      ? `No responde el backend en ${args.baseUrl}. Arráncalo con el perfil dev y vuelve a intentarlo.`
      : `El backend en ${args.baseUrl} no ha devuelto las categorías (${failure.code ?? failure.message}).`)
    return 1
  }
  if (!Array.isArray(categories) || categories.length === 0) {
    error('No hay categorías activas: sin ellas no se pueden crear incidencias.')
    return 1
  }

  let operators
  let technicians
  try {
    const staff = await Promise.all([...OPERATORS, ...TECHNICIANS].map(email => api.login(email, DEV_PASSWORD)))
    operators = staff.slice(0, OPERATORS.length)
    technicians = staff.slice(OPERATORS.length)
  } catch (failure) {
    const code = failure instanceof ApiError ? failure.code : failure.message
    error(`El personal de ejemplo no puede entrar (${code}). ¿Está el backend arrancado con el perfil dev?`)
    return 1
  }

  // Los departamentos de cada técnico (spec identity/011): solo empieza una incidencia uno de su departamento
  let technicianDepartments
  try {
    const profiles = await Promise.all(technicians.map(token => api.request('GET', '/api/v1/users/me', { token })))
    technicianDepartments = profiles.map(profile => (profile.departments ?? []).map(department => department.id))
  } catch (failure) {
    error(`No se han podido leer los departamentos de los técnicos (${failure instanceof ApiError ? failure.code : failure.message}).`)
    return 1
  }
  const uncovered = categories.filter(category => !technicianDepartments.some(ids => ids.includes(category.departmentId)))
  if (uncovered.length > 0) {
    // Una línea por departamento, con todas sus categorías
    for (const [departmentId, list] of Map.groupBy(uncovered, category => category.departmentId)) {
      const names = list.map(category => `«${category.name}»`).join(', ')
      error(`El departamento ${departmentId} (categorías ${names}) no tiene técnicos: nadie podría empezar sus incidencias.`)
    }
    error('Asigna un técnico a cada departamento (PUT /api/v1/users/{id}/departments) y vuelve a intentarlo.')
    return 1
  }

  log(`Registrando ${args.citizens} ciudadanos…`)
  const citizens = buildCitizens(args.citizens, args.seed)
  const citizenTokens = new Array(citizens.length)
  const citizenErrors = {}
  await forEachConcurrently(citizens, args.concurrency, async citizen => {
    let current = 'registrar o entrar'
    try {
      citizenTokens[citizen.index] = await api.registerOrLogin({ ...citizen, password: DEMO_PASSWORD })
      if (citizen.emailEnabled) {
        current = 'activar el correo'
        await api.request('PUT', '/api/v1/notification-preferences', {
          token: citizenTokens[citizen.index], body: { emailEnabled: true },
        })
      }
    } catch (failure) {
      const key = `${current}: ${failure instanceof ApiError ? failure.code : failure.message}`
      citizenErrors[key] = (citizenErrors[key] ?? 0) + 1
    }
  })
  if (Object.keys(citizenErrors).length > 0) {
    error('Algunos ciudadanos han fallado:')
    for (const [key, count] of Object.entries(citizenErrors)) error(`  ${count} × ${key}`)
    return 1
  }

  const plans = buildPlan({
    incidents: args.incidents, citizens: args.citizens, seed: args.seed, categories,
    operators: operators.length, technicianDepartments,
  })
  log(`Creando ${plans.length} incidencias (${args.concurrency} a la vez)…`)
  const step = Math.max(1, Math.round(plans.length / 10))
  const summary = await runPlans(plans, {
    api,
    tokens: { CITIZEN: citizenTokens, OPERATOR: operators, TECHNICIAN: technicians },
    concurrency: args.concurrency,
    onProgress: (done, total) => { if (done % step === 0 || done === total) log(`  ${done} de ${total}`) },
  })

  printSummary(summary, plans.length, (Date.now() - started) / 1000, log)
  return Object.keys(summary.errors).length === 0 ? 0 : 1
}

function printSummary(summary, total, seconds, log) {
  log('')
  log(`Incidencias creadas: ${summary.created} de ${total} (${summary.photos} con foto), en ${Math.round(seconds)} s`)
  log('Estado final:')
  for (const status of Object.keys(FINAL_STATUS_SHARE)) {
    log(`  ${status.padEnd(12)} ${String(summary.byStatus[status] ?? 0).padStart(6)}`)
  }
  const errors = Object.entries(summary.errors)
  if (errors.length === 0) {
    log('Sin errores.')
  } else {
    log(`Errores (${total - summary.completed} incidencias sin terminar):`)
    for (const [key, count] of errors) log(`  ${count} × ${key}`)
  }
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  try {
    process.exitCode = await main(process.argv.slice(2))
  } catch (failure) {
    // Algo que no se esperaba: se dice en una línea, sin la traza, y termina con 1
    console.error(`Error inesperado: ${failure.message}`)
    process.exitCode = 1
  }
}
