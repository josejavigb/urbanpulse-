// El plan de la demo (spec identity/010): qué ciudadanos se crean y, para cada incidencia, sus datos y los pasos que la
// llevan a su estado final, cada uno con el rol que exige la API. Es lógica pura, sin red: con la misma semilla sale
// siempre el mismo plan (criterio 2).
import { createRandom } from './random.mjs'
import { locationSource, nearbyPlace, randomPlace } from './places.mjs'
import { duplicateTitle, incidentText, personName, reason } from './texts.mjs'

/** Reparto de los estados finales, en tanto por ciento (criterio 2). */
export const FINAL_STATUS_SHARE = {
  REPORTED: 15, VALIDATED: 10, REJECTED: 8, ASSIGNED: 15, IN_PROGRESS: 15, RESOLVED: 15, CLOSED: 17, REOPENED: 5,
}

const PRIORITY_WEIGHTS = { LOW: 25, MEDIUM: 40, HIGH: 25, URGENT: 10 }
const PHOTO_SHARE = 0.3
const DUPLICATE_SHARE = 0.05
const EMAIL_SHARE = 0.03
const PRIORITY_SHARE = 0.7
const STAFF_COMMENT_SHARE = 0.25
const REQUEST_INFO_SHARE = 1 / 3

export const DEMO_PASSWORD = 'urbanpulse-demo'

/** Los ciudadanos de la demo: ciudadano.demo001@urbanpulse.dev y siguientes, y un 3 % con el correo activado. */
export function buildCitizens(count, seed) {
  const random = createRandom(seed ^ 0x5eed)
  return Array.from({ length: count }, (_, index) => ({
    index,
    email: `ciudadano.demo${String(index + 1).padStart(3, '0')}@urbanpulse.dev`,
    fullName: personName(random),
    emailEnabled: random.chance(EMAIL_SHARE),
  }))
}

/** Cuántas incidencias acaban en cada estado: cuotas exactas por el método del mayor resto, no sorteadas. */
export function finalStatusQuotas(total) {
  const exact = Object.entries(FINAL_STATUS_SHARE).map(([status, share]) => [status, (total * share) / 100])
  const quotas = Object.fromEntries(exact.map(([status, value]) => [status, Math.floor(value)]))
  let missing = total - Object.values(quotas).reduce((sum, value) => sum + value, 0)
  for (const [status] of [...exact].sort((a, b) => (b[1] % 1) - (a[1] % 1))) {
    if (missing === 0) break
    quotas[status]++
    missing--
  }
  return quotas
}

/**
 * Un plan por incidencia. `categories` son las activas de GET /api/v1/categories ({ id, name, departmentId });
 * `operators`, cuántos operadores hay para repartir el trabajo, y `technicianDepartments`, los ids de los departamentos
 * de cada técnico, por su índice (spec lifecycle/010): solo empieza una incidencia un técnico de su departamento.
 */
export function buildPlan({ incidents, citizens, seed, categories, operators, technicianDepartments }) {
  if (categories.length === 0) throw new Error('No hay categorías activas para crear incidencias')
  const random = createRandom(seed)
  const statuses = random.shuffle(
    Object.entries(finalStatusQuotas(incidents)).flatMap(([status, count]) => Array(count).fill(status)))
  const plans = []
  const originals = []
  for (let index = 0; index < incidents; index++) {
    // Unos pocos ciudadanos comunican muchas incidencias, y la mayoría, pocas
    const owner = Math.min(citizens - 1, Math.floor(citizens * random.next() ** 1.7))
    const original = originals.length > 0 && random.chance(DUPLICATE_SHARE) ? random.pick(originals) : null
    const category = original ? categories.find(c => c.id === original.categoryId) : random.pick(categories)
    const text = incidentText(random, category.name)
    const place = original ? nearbyPlace(random, original) : randomPlace(random)
    plans.push({
      index,
      owner,
      categoryId: category.id,
      title: original ? duplicateTitle(random, original.title) : text.title,
      description: text.description,
      latitude: place.latitude,
      longitude: place.longitude,
      ...locationSource(random),
      photo: random.chance(PHOTO_SHARE),
      duplicateOf: original ? original.index : null,
      finalStatus: statuses[index],
      steps: steps(random, statuses[index], owner, random.int(0, operators - 1),
        technicianOf(random, technicianDepartments, category.departmentId), category.departmentId),
    })
    if (!original) originals.push(plans[index])
  }
  return plans
}

// Un técnico al azar entre los del departamento (spec lifecycle/010); sin ninguno, :start daría siempre 403
function technicianOf(random, technicianDepartments, departmentId) {
  const candidates = technicianDepartments.flatMap((departments, index) => departments.includes(departmentId) ? [index] : [])
  if (candidates.length === 0) throw new Error(`El departamento ${departmentId} no tiene técnicos que puedan empezar sus incidencias`)
  return random.pick(candidates)
}

// Los pasos hasta el estado final, en el orden que permite el ciclo de vida (spec lifecycle/001 y 002)
function steps(random, finalStatus, owner, operator, technician, departmentId) {
  const op = { role: 'OPERATOR', index: operator }
  const tech = { role: 'TECHNICIAN', index: technician }
  const citizen = { role: 'CITIZEN', index: owner }
  const list = []
  const add = (action, actor, body) => list.push(body === undefined ? { action, actor } : { action, actor, body })

  if (finalStatus === 'REPORTED') {
    if (random.chance(REQUEST_INFO_SHARE)) {
      add('request-info', op, { reason: reason(random, 'requestInfo') })
      add('comment', citizen, { body: reason(random, 'reply') })
    }
    return list
  }
  if (finalStatus === 'REJECTED' && random.chance(0.5)) {
    add('reject', op, { reason: reason(random, 'reject') })
    return list
  }
  add('validate', op, { reason: reason(random, 'validate') })
  if (random.chance(PRIORITY_SHARE)) {
    add('set-priority', op, { priority: random.weighted(PRIORITY_WEIGHTS), reason: reason(random, 'priority') })
  }
  if (finalStatus === 'VALIDATED') return list
  if (finalStatus === 'REJECTED') {
    add('reject', op, { reason: reason(random, 'reject') })
    return list
  }
  // Al departamento de su categoría (AGENTS.md, CatalogService.departmentOf)
  add('assign', op, { departmentId, reason: reason(random, 'assign') })
  if (finalStatus === 'ASSIGNED') return list
  // El técnico que empieza es el que resuelve (spec lifecycle/002)
  add('start', tech)
  if (random.chance(STAFF_COMMENT_SHARE)) add('comment', tech, { body: reason(random, 'staffComment') })
  if (finalStatus === 'IN_PROGRESS') return list
  add('resolve', tech, { reason: reason(random, 'resolve') })
  if (finalStatus === 'CLOSED') add('close', op, { reason: reason(random, 'close') })
  if (finalStatus === 'REOPENED') add('reopen', random.chance(0.5) ? citizen : op, { reason: reason(random, 'reopen') })
  return list
}
