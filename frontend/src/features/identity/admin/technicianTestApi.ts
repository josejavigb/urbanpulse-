import { http, HttpResponse } from 'msw'
import { server } from '../../../test/server'
import type { Department } from './adminApi'

type FakeTechnician = { id: number; fullName: string; email: string; departmentIds: number[] }

// La API de técnicos simulada con estado, como en el backend (spec identity/011): GET /users?role=TECHNICIAN por
// páginas de pageSize (el pageToken es la posición), GET /users/{id}/departments y PUT /users/{id}/departments. Los dos
// últimos dan 404 si el usuario no existe y 422 USER_NOT_TECHNICIAN si no es técnico; el PUT, además, 422
// INVALID_DEPARTMENT si algún departamento no existe o está inactivo.
export function technicianApi({ technicians = [] as FakeTechnician[], departments = [] as Department[], notTechnicians = [] as number[], pageSize = 20 } = {}) {
  const state = { technicians: structuredClone(technicians), departments: structuredClone(departments), notTechnicians: [...notTechnicians] }
  const requests: { method: string; path: string; body?: unknown }[] = []
  const problem = (status: number, code: string) => HttpResponse.json({ status, code }, { status })
  const active = () => state.departments.filter(department => department.active)
    .sort((a, b) => a.name.localeCompare(b.name, 'es'))
  const summaries = (ids: number[]) => state.departments.filter(department => ids.includes(department.id) && department.active)
    .sort((a, b) => a.name.localeCompare(b.name, 'es')).map(({ id, name }) => ({ id, name }))

  server.use(
    http.get('*/api/v1/departments', () => HttpResponse.json(active())),
    http.get('*/api/v1/users', ({ request }) => {
      const url = new URL(request.url)
      requests.push({ method: 'GET', path: `/users${url.search}` })
      const from = Number(url.searchParams.get('pageToken') ?? 0)
      const page = state.technicians.slice(from, from + pageSize)
      const next = from + pageSize < state.technicians.length ? String(from + pageSize) : undefined
      return HttpResponse.json({
        items: page.map(({ departmentIds, ...technician }) => ({ ...technician, departments: summaries(departmentIds) })),
        ...(next ? { nextPageToken: next } : {}),
      })
    }),
    http.get('*/api/v1/users/:id/departments', ({ params }) => {
      const id = Number(params.id)
      requests.push({ method: 'GET', path: `/users/${id}/departments` })
      if (state.notTechnicians.includes(id)) return problem(422, 'USER_NOT_TECHNICIAN')
      const technician = state.technicians.find(candidate => candidate.id === id)
      if (!technician) return problem(404, 'USER_NOT_FOUND')
      return HttpResponse.json({ userId: id, departments: summaries(technician.departmentIds) })
    }),
    http.put('*/api/v1/users/:id/departments', async ({ params, request }) => {
      const id = Number(params.id)
      const body = await request.json() as { departmentIds: number[] }
      requests.push({ method: 'PUT', path: `/users/${id}/departments`, body })
      if (state.notTechnicians.includes(id)) return problem(422, 'USER_NOT_TECHNICIAN')
      const technician = state.technicians.find(candidate => candidate.id === id)
      if (!technician) return problem(404, 'USER_NOT_FOUND')
      if (body.departmentIds.some(departmentId => !active().some(department => department.id === departmentId))) {
        return problem(422, 'INVALID_DEPARTMENT')
      }
      technician.departmentIds = body.departmentIds
      return HttpResponse.json({ userId: id, departments: summaries(body.departmentIds) })
    }),
  )
  return { state, requests }
}
