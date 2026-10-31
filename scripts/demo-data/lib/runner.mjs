import { ApiError } from './api.mjs'
import { photoPng } from './png.mjs'

// Ejecuta los planes de la demo contra la API (spec identity/010, criterio 3): varias incidencias a la vez, pero los
// pasos de cada una en orden y con el token de su rol. Un error se cuenta con su code y deja de lado el resto de esa
// incidencia; las demás siguen.
const PHOTO_COLORS = [[120, 130, 140], [70, 110, 160], [150, 120, 80], [90, 140, 90], [160, 90, 80]]

/** tokens: { CITIZEN: [...], OPERATOR: [...], TECHNICIAN: [...] }, por el índice de cada persona en el plan. */
export async function runPlans(plans, { api, tokens, concurrency, onProgress = () => {} }) {
  const summary = { created: 0, completed: 0, photos: 0, byStatus: {}, errors: {} }
  let next = 0
  let done = 0

  async function runOne(plan) {
    const owner = tokens.CITIZEN[plan.owner]
    let current = 'crear la incidencia'
    try {
      const incident = await api.request('POST', '/api/v1/incidents', {
        token: owner,
        body: {
          title: plan.title,
          description: plan.description,
          categoryId: plan.categoryId,
          latitude: plan.latitude,
          longitude: plan.longitude,
          locationSource: plan.locationSource,
          ...(plan.accuracyMeters === undefined ? {} : { accuracyMeters: plan.accuracyMeters }),
        },
      })
      summary.created++
      if (plan.photo) {
        current = 'subir la foto'
        await api.upload(owner, incident.id, photoPng(PHOTO_COLORS[plan.index % PHOTO_COLORS.length]))
        summary.photos++
      }
      for (const step of plan.steps) {
        current = step.action
        const token = tokens[step.actor.role][step.actor.index]
        const path = step.action === 'comment'
          ? `/api/v1/incidents/${incident.id}/comments`
          : `/api/v1/incidents/${incident.id}:${step.action}`
        await api.request('POST', path, { token, body: step.body })
      }
      summary.completed++
      summary.byStatus[plan.finalStatus] = (summary.byStatus[plan.finalStatus] ?? 0) + 1
    } catch (error) {
      const code = error instanceof ApiError ? error.code : error.message
      const key = `${current}: ${code}`
      summary.errors[key] = (summary.errors[key] ?? 0) + 1
    }
  }

  async function worker() {
    while (next < plans.length) {
      const plan = plans[next++]
      await runOne(plan)
      onProgress(++done, plans.length)
    }
  }

  await Promise.all(Array.from({ length: Math.min(concurrency, plans.length) }, worker))
  return summary
}
