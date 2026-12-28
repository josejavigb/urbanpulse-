import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { buildCitizens, buildPlan, FINAL_STATUS_SHARE, finalStatusQuotas } from './plan.mjs'

// Las 8 categorías reales del catálogo, con su departamento (migraciones de identity)
const CATEGORIES = [
  { id: 1, name: 'Agua y alcantarillado', departmentId: 1 },
  { id: 2, name: 'Alumbrado público', departmentId: 2 },
  { id: 3, name: 'Calzada y aceras', departmentId: 6 },
  { id: 4, name: 'Limpieza viaria', departmentId: 3 },
  { id: 5, name: 'Mobiliario urbano', departmentId: 6 },
  { id: 6, name: 'Parques y jardines', departmentId: 5 },
  { id: 7, name: 'Residuos y contenedores', departmentId: 3 },
  { id: 8, name: 'Señalización y semáforos', departmentId: 4 },
]
// Los departamentos de cada técnico, por índice, como en el perfil dev (spec identity/011): el 6 tiene dos técnicos
const TECHNICIAN_DEPARTMENTS = [[6, 2], [1], [2], [3], [4], [5], [6], [3, 5], [1, 4]]
const plan = (seed = 42, incidents = 2000) => buildPlan({
  incidents, citizens: 300, seed, categories: CATEGORIES, operators: 4, technicianDepartments: TECHNICIAN_DEPARTMENTS,
})

// Distancia aproximada en metros entre dos puntos cercanos (solo para el test)
function meters(a, b) {
  const dy = (a.latitude - b.latitude) * 111_320
  const dx = (a.longitude - b.longitude) * 111_320 * Math.cos((a.latitude * Math.PI) / 180)
  return Math.hypot(dx, dy)
}

describe('plan de la demo', () => {
  it('con la misma semilla sale el mismo plan, y con otra, otro (criterio 2)', () => {
    assert.deepEqual(plan(7), plan(7))
    assert.notDeepEqual(plan(7), plan(8))
  })

  it('reparte los estados finales a ±2 puntos del objetivo (criterio 2)', () => {
    const plans = plan()
    for (const [status, share] of Object.entries(FINAL_STATUS_SHARE)) {
      const actual = (100 * plans.filter(p => p.finalStatus === status).length) / plans.length
      assert.ok(Math.abs(actual - share) <= 2, `${status}: ${actual} % frente a ${share} %`)
    }
  })

  it('las cuotas suman siempre el total, también con pocas incidencias', () => {
    for (const total of [1, 7, 50, 1999, 2000]) {
      assert.equal(Object.values(finalStatusQuotas(total)).reduce((a, b) => a + b, 0), total)
    }
  })

  it('cada paso lo hace su rol y en un orden que el ciclo de vida permite (criterio 3)', () => {
    const operatorActions = new Set(['validate', 'reject', 'request-info', 'assign', 'set-priority', 'close'])
    for (const p of plan()) {
      let state = 'REPORTED'
      let starter = null
      for (const step of p.steps) {
        if (operatorActions.has(step.action)) assert.equal(step.actor.role, 'OPERATOR', `${step.action} lo hace el operador`)
        if (step.action === 'request-info') assert.equal(state, 'REPORTED')
        if (step.action === 'comment' && step.actor.role === 'CITIZEN') assert.equal(step.actor.index, p.owner, 'solo comenta su dueño')
        if (step.action === 'start') { assert.equal(step.actor.role, 'TECHNICIAN'); starter = step.actor.index }
        if (step.action === 'resolve') assert.deepEqual(step.actor, { role: 'TECHNICIAN', index: starter }, 'resuelve quien empezó')
        if (step.action === 'reopen') {
          assert.equal(state, 'RESOLVED')
          assert.ok(step.actor.role === 'OPERATOR' || step.actor.index === p.owner)
        }
        if (step.action === 'close') {
          assert.equal(state, 'RESOLVED')
          assert.ok(step.body?.reason, 'cerrar lleva motivo (spec lifecycle/027)')
        }
        state = { validate: 'VALIDATED', reject: 'REJECTED', assign: 'ASSIGNED', start: 'IN_PROGRESS',
          resolve: 'RESOLVED', close: 'CLOSED', reopen: 'REOPENED' }[step.action] ?? state
      }
      assert.equal(state, p.finalStatus, `la incidencia ${p.index} acaba en su estado final`)
    }
  })

  it('usa categorías activas, asigna a su departamento y las casi repetidas quedan a menos de 30 m (criterio 5)', () => {
    const plans = plan()
    for (const p of plans) {
      const category = CATEGORIES.find(c => c.id === p.categoryId)
      assert.ok(category)
      const assign = p.steps.find(s => s.action === 'assign')
      if (assign) assert.equal(assign.body.departmentId, category.departmentId)
      if (p.duplicateOf !== null) {
        const original = plans[p.duplicateOf]
        assert.equal(p.categoryId, original.categoryId)
        assert.ok(meters(p, original) < 30, `${meters(p, original)} m`)
      }
    }
    const duplicates = plans.filter(p => p.duplicateOf !== null).length
    const photos = plans.filter(p => p.photo).length
    assert.ok(duplicates > 50 && duplicates < 150, `${duplicates} casi repetidas`)
    assert.ok(photos > 500 && photos < 700, `${photos} con foto`)
  })

  it('empieza cada incidencia un técnico del departamento al que se asignó (spec lifecycle/010, criterio 18)', () => {
    let started = 0
    for (const p of plan()) {
      const assign = p.steps.find(step => step.action === 'assign')
      const start = p.steps.find(step => step.action === 'start')
      if (!start) continue
      started++
      assert.ok(TECHNICIAN_DEPARTMENTS[start.actor.index].includes(assign.body.departmentId),
        `la incidencia ${p.index} la empieza el técnico ${start.actor.index}, que no es del departamento ${assign.body.departmentId}`)
    }
    assert.ok(started > 0)
  })

  it('reparte el trabajo entre todos los técnicos de un departamento', () => {
    const startersOf6 = new Set(plan().flatMap(p => {
      const assign = p.steps.find(step => step.action === 'assign')
      const start = p.steps.find(step => step.action === 'start')
      return start && assign.body.departmentId === 6 ? [start.actor.index] : []
    }))
    assert.deepEqual([...startersOf6].sort(), [0, 6])
  })

  it('si un departamento no tiene técnicos, lo dice con un error claro', () => {
    assert.throws(() => buildPlan({
      incidents: 50, citizens: 10, seed: 1, categories: CATEGORIES, operators: 4, technicianDepartments: [[1], [2]],
    }), /El departamento \d+ no tiene técnicos/)
  })

  it('crea los ciudadanos con su correo de demo y un 3 % con el correo activado', () => {
    const citizens = buildCitizens(300, 42)
    assert.equal(citizens[0].email, 'ciudadano.demo001@urbanpulse.dev')
    assert.equal(citizens[299].email, 'ciudadano.demo300@urbanpulse.dev')
    assert.equal(new Set(citizens.map(c => c.email)).size, 300)
    const withEmail = citizens.filter(c => c.emailEnabled).length
    assert.ok(withEmail >= 2 && withEmail <= 20, `${withEmail} con correo`)
    assert.deepEqual(buildCitizens(300, 42), citizens)
  })
})
