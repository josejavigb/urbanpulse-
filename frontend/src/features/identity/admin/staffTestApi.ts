import { http, HttpResponse } from 'msw'
import { server } from '../../../test/server'
import type { Department, StaffRole } from './adminApi'

type FakeStaffUser = { id: number; fullName: string; email: string; role: StaffRole; departmentIds: number[] }

// La API de cuentas de personal simulada con estado, como en el backend (spec identity/012): GET /users, de la más
// reciente a la más antigua, por páginas de pageSize (el pageToken es la posición), y POST /users, que pone la cuenta
// nueva la primera. El alta da 409 EMAIL_ALREADY_REGISTERED con un correo repetido (sin distinguir mayúsculas), 422
// INVALID_DEPARTMENT con un departamento inexistente o inactivo y 422 USER_NOT_TECHNICIAN con departamentos para
// quien no es técnico.
export function staffApi({ staff = [] as FakeStaffUser[], departments = [] as Department[], pageSize = 20 } = {}) {
  const state = { staff: structuredClone(staff), departments: structuredClone(departments) }
  const requests: { method: string; path: string; body?: unknown }[] = []
  const problem = (status: number, code: string) => HttpResponse.json({ status, code }, { status })
  const active = () => state.departments.filter(department => department.active)
    .sort((a, b) => a.name.localeCompare(b.name, 'es'))
  const summaries = (ids: number[]) => active().filter(department => ids.includes(department.id))
    .map(({ id, name }) => ({ id, name }))
  const toResponse = ({ departmentIds, ...user }: FakeStaffUser) => ({ ...user, departments: summaries(departmentIds) })

  server.use(
    http.get('*/api/v1/departments', () => HttpResponse.json(active())),
    http.get('*/api/v1/users', ({ request }) => {
      const url = new URL(request.url)
      requests.push({ method: 'GET', path: `/users${url.search}` })
      const from = Number(url.searchParams.get('pageToken') ?? 0)
      const next = from + pageSize < state.staff.length ? String(from + pageSize) : undefined
      return HttpResponse.json({
        items: state.staff.slice(from, from + pageSize).map(toResponse),
        ...(next ? { nextPageToken: next } : {}),
      })
    }),
    http.post('*/api/v1/users', async ({ request }) => {
      const body = await request.json() as { fullName: string; email: string; password: string; role: StaffRole; departmentIds: number[] }
      requests.push({ method: 'POST', path: '/users', body })
      if (state.staff.some(user => user.email.toLowerCase() === body.email.toLowerCase())) return problem(409, 'EMAIL_ALREADY_REGISTERED')
      if (body.role !== 'TECHNICIAN' && body.departmentIds.length > 0) return problem(422, 'USER_NOT_TECHNICIAN')
      if (body.departmentIds.some(id => !active().some(department => department.id === id))) return problem(422, 'INVALID_DEPARTMENT')
      const created = { id: 100 + state.staff.length, fullName: body.fullName, email: body.email.toLowerCase(), role: body.role, departmentIds: body.departmentIds }
      state.staff.unshift(created)
      return HttpResponse.json(toResponse(created), { status: 201 })
    }),
  )
  return { state, requests }
}
