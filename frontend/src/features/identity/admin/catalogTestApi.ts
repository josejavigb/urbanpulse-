import { http, HttpResponse } from 'msw'
import { server } from '../../../test/server'
import type { Category, Department } from './adminApi'

// La API de catálogos simulada con estado: lo que se crea o cambia sale en la siguiente lista, como en el backend
// (spec identity/006). Los nombres repetidos dan 409 y dar de baja un departamento con categorías activas, 409.
export function catalogApi({ departments = [] as Department[], categories = [] as Category[] } = {}) {
  const state = { departments: structuredClone(departments), categories: structuredClone(categories) }
  const requests: { method: string; path: string; body?: unknown }[] = []
  const problem = (status: number, code: string) => HttpResponse.json({ status, code }, { status })
  const byName = <T extends { name: string }>(items: T[]) => [...items].sort((a, b) => a.name.localeCompare(b.name, 'es'))
  const taken = (items: { id: number; name: string }[], name: string, id?: number) =>
    items.some(item => item.id !== id && item.name.toLowerCase() === name.toLowerCase())

  server.use(
    http.get('*/api/v1/departments', () => HttpResponse.json(byName(state.departments))),
    http.get('*/api/v1/categories', () => HttpResponse.json(byName(state.categories))),
    http.post('*/api/v1/departments', async ({ request }) => {
      const body = await request.json() as { name: string }
      requests.push({ method: 'POST', path: '/departments', body })
      if (taken(state.departments, body.name)) return problem(409, 'DEPARTMENT_NAME_TAKEN')
      const created = { id: 100 + state.departments.length, name: body.name, active: true }
      state.departments.push(created)
      return HttpResponse.json(created, { status: 201 })
    }),
    http.post('*/api/v1/categories', async ({ request }) => {
      const body = await request.json() as { name: string; departmentId: number }
      requests.push({ method: 'POST', path: '/categories', body })
      if (taken(state.categories, body.name)) return problem(409, 'CATEGORY_NAME_TAKEN')
      if (!state.departments.some(department => department.id === body.departmentId && department.active)) return problem(422, 'INVALID_DEPARTMENT')
      const created = { id: 200 + state.categories.length, name: body.name, departmentId: body.departmentId, active: true }
      state.categories.push(created)
      return HttpResponse.json(created, { status: 201 })
    }),
    http.patch('*/api/v1/:kind/:id', async ({ params, request }) => {
      const body = await request.json() as { name?: string; departmentId?: number }
      const kind = params.kind as 'departments' | 'categories'
      const id = Number(params.id)
      requests.push({ method: 'PATCH', path: `/${kind}/${id}`, body })
      const items: { id: number; name: string; departmentId?: number }[] = state[kind]
      if (body.name && taken(items, body.name, id)) return problem(409, kind === 'departments' ? 'DEPARTMENT_NAME_TAKEN' : 'CATEGORY_NAME_TAKEN')
      const item = items.find(candidate => candidate.id === id)!
      Object.assign(item, body)
      return HttpResponse.json(item)
    }),
    http.post('*/api/v1/:kind/:action', ({ params }) => {
      const [id, action] = String(params.action).split(':')
      const kind = params.kind as 'departments' | 'categories'
      requests.push({ method: 'POST', path: `/${kind}/${id}:${action}` })
      const item = (state[kind] as { id: number; active: boolean }[]).find(candidate => candidate.id === Number(id))!
      if (action === 'deactivate' && kind === 'departments'
        && state.categories.some(category => category.departmentId === item.id && category.active)) {
        return problem(409, 'DEPARTMENT_IN_USE')
      }
      item.active = action === 'activate'
      return HttpResponse.json(item)
    }),
  )
  return { state, requests }
}
