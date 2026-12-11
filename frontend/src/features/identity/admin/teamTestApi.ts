import { http, HttpResponse } from 'msw'
import { server } from '../../../test/server'
import type { Department, Team, TeamMember } from './adminApi'

export type FakeTeam = { id: number; departmentId: number; name: string; active: boolean; memberIds: number[] }

// La API de equipos simulada con estado, como en el backend (spec identity/014): lo que se crea o cambia sale en la
// siguiente lista. Nombres repetidos en el departamento, 409 TEAM_NAME_TAKEN; departamento de baja al crear, reactivar
// o fijar miembros, 422 INVALID_DEPARTMENT; un miembro que no es técnico del departamento, 422 INVALID_TEAM_MEMBER;
// un equipo que no existe, 404 TEAM_NOT_FOUND. technicians son los técnicos de cada departamento, por id.
export function teamApi({ departments = [] as Department[], teams = [] as FakeTeam[], technicians = {} as Record<number, TeamMember[]> } = {}) {
  const state = { departments: structuredClone(departments), teams: structuredClone(teams), technicians: structuredClone(technicians) }
  const requests: { method: string; path: string; body?: unknown }[] = []
  const problem = (status: number, code: string) => HttpResponse.json({ status, code }, { status })
  const byName = <T extends { name: string }>(items: T[]) => [...items].sort((a, b) => a.name.localeCompare(b.name, 'es'))
  const department = (id: number) => state.departments.find(candidate => candidate.id === id)
  const technicianName = (id: number) => Object.values(state.technicians).flat().find(technician => technician.id === id)?.fullName ?? `Técnico ${id}`
  const response = (team: FakeTeam): Team => ({
    id: team.id, departmentId: team.departmentId, name: team.name, active: team.active,
    members: team.memberIds.map(id => ({ id, fullName: technicianName(id) })).sort((a, b) => a.fullName.localeCompare(b.fullName, 'es')),
  })
  const taken = (departmentId: number, name: string, id?: number) => state.teams.some(team =>
    team.id !== id && team.departmentId === departmentId && team.name.toLowerCase() === name.trim().toLowerCase())

  server.use(
    http.get('*/api/v1/departments', () => HttpResponse.json(byName(state.departments))),
    http.get('*/api/v1/departments/:id/teams', ({ params, request }) => {
      const id = Number(params.id)
      requests.push({ method: 'GET', path: `/departments/${id}/teams${new URL(request.url).search}` })
      if (!department(id)) return problem(404, 'DEPARTMENT_NOT_FOUND')
      return HttpResponse.json(byName(state.teams.filter(team => team.departmentId === id)).map(response))
    }),
    http.post('*/api/v1/departments/:id/teams', async ({ params, request }) => {
      const id = Number(params.id)
      const body = await request.json() as { name: string }
      requests.push({ method: 'POST', path: `/departments/${id}/teams`, body })
      if (!department(id)) return problem(404, 'DEPARTMENT_NOT_FOUND')
      if (!department(id)!.active) return problem(422, 'INVALID_DEPARTMENT')
      if (taken(id, body.name)) return problem(409, 'TEAM_NAME_TAKEN')
      const created: FakeTeam = { id: 500 + state.teams.length, departmentId: id, name: body.name.trim(), active: true, memberIds: [] }
      state.teams.push(created)
      return HttpResponse.json(response(created), { status: 201 })
    }),
    http.get('*/api/v1/departments/:id/technicians', ({ params }) => {
      const id = Number(params.id)
      requests.push({ method: 'GET', path: `/departments/${id}/technicians` })
      return HttpResponse.json([...(state.technicians[id] ?? [])].sort((a, b) => a.fullName.localeCompare(b.fullName, 'es')))
    }),
    http.get('*/api/v1/teams/:id', ({ params }) => {
      const id = Number(params.id)
      requests.push({ method: 'GET', path: `/teams/${id}` })
      const team = state.teams.find(candidate => candidate.id === id)
      return team ? HttpResponse.json(response(team)) : problem(404, 'TEAM_NOT_FOUND')
    }),
    http.patch('*/api/v1/teams/:id', async ({ params, request }) => {
      const id = Number(params.id)
      const body = await request.json() as { name: string }
      requests.push({ method: 'PATCH', path: `/teams/${id}`, body })
      const team = state.teams.find(candidate => candidate.id === id)
      if (!team) return problem(404, 'TEAM_NOT_FOUND')
      if (taken(team.departmentId, body.name, id)) return problem(409, 'TEAM_NAME_TAKEN')
      team.name = body.name.trim()
      return HttpResponse.json(response(team))
    }),
    http.post('*/api/v1/teams/:action', ({ params }) => {
      const [id, action] = String(params.action).split(':')
      requests.push({ method: 'POST', path: `/teams/${id}:${action}` })
      const team = state.teams.find(candidate => candidate.id === Number(id))
      if (!team) return problem(404, 'TEAM_NOT_FOUND')
      if (action === 'activate' && !department(team.departmentId)?.active) return problem(422, 'INVALID_DEPARTMENT')
      team.active = action === 'activate'
      return HttpResponse.json(response(team))
    }),
    http.put('*/api/v1/teams/:id/members', async ({ params, request }) => {
      const id = Number(params.id)
      const body = await request.json() as { memberIds: number[] }
      requests.push({ method: 'PUT', path: `/teams/${id}/members`, body })
      const team = state.teams.find(candidate => candidate.id === id)
      if (!team) return problem(404, 'TEAM_NOT_FOUND')
      if (!department(team.departmentId)?.active) return problem(422, 'INVALID_DEPARTMENT')
      const allowed = (state.technicians[team.departmentId] ?? []).map(technician => technician.id)
      if (body.memberIds.some(memberId => !allowed.includes(memberId))) return problem(422, 'INVALID_TEAM_MEMBER')
      team.memberIds = [...new Set(body.memberIds)]
      return HttpResponse.json(response(team))
    }),
  )
  return { state, requests }
}
