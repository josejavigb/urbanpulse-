import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { afterAll, afterEach, beforeAll } from 'vitest'
import type { User } from '../session/context'

// API simulada con MSW para los tests de la base (spec frontend/001). Un usuario de ejemplo por rol, como el perfil
// dev del backend; el token de cada uno es "token-<id>".
export const PASSWORD = 'urbanpulse-dev'

export const users: Record<string, User> = {
  CITIZEN: { id: 1, email: 'ciudadano@urbanpulse.dev', fullName: 'Ciudadana de ejemplo', role: 'CITIZEN', createdAt: '2026-10-01T10:00:00Z', departments: [], teamIds: [] },
  OPERATOR: { id: 2, email: 'operador@urbanpulse.dev', fullName: 'Operador de ejemplo', role: 'OPERATOR', createdAt: '2026-10-01T10:00:00Z', departments: [], teamIds: [] },
  TECHNICIAN: {
    id: 3, email: 'tecnico@urbanpulse.dev', fullName: 'Técnica de ejemplo', role: 'TECHNICIAN', createdAt: '2026-10-01T10:00:00Z',
    departments: [{ id: 2, name: 'Alumbrado público' }, { id: 1, name: 'Vía pública' }], teamIds: [],
  },
  ADMIN: { id: 4, email: 'admin@urbanpulse.dev', fullName: 'Administrador de ejemplo', role: 'ADMIN', createdAt: '2026-10-01T10:00:00Z', departments: [], teamIds: [] },
  AUDITOR: { id: 5, email: 'auditor@urbanpulse.dev', fullName: 'Auditora de ejemplo', role: 'AUDITOR', createdAt: '2026-10-01T10:00:00Z', departments: [], teamIds: [] },
}

export const tokenOf = (user: User) => `token-${user.id}`

function problem(status: number, code: string, extra: Record<string, unknown> = {}) {
  return HttpResponse.json({ status, code, requestId: 'req-test', ...extra }, { status })
}

export const handlers = [
  http.post('*/api/v1/auth/login', async ({ request }) => {
    const { email, password } = await request.json() as { email: string; password: string }
    const user = Object.values(users).find(candidate => candidate.email === email)
    if (!user || password !== PASSWORD) return problem(401, 'INVALID_CREDENTIALS')
    return HttpResponse.json({ accessToken: tokenOf(user), tokenType: 'Bearer', expiresInSeconds: 3600 })
  }),
  http.post('*/api/v1/auth/register', async ({ request }) => {
    const { fullName, email } = await request.json() as { fullName: string; email: string }
    if (Object.values(users).some(user => user.email === email)) return problem(409, 'EMAIL_ALREADY_REGISTERED')
    const user: User = { id: 99, email, fullName, role: 'CITIZEN', createdAt: '2026-10-30T10:00:00Z', departments: [], teamIds: [] }
    users[`NEW-${email}`] = user
    return HttpResponse.json(user)
  }),
  http.get('*/api/v1/users/me', ({ request }) => {
    const token = request.headers.get('Authorization')?.replace('Bearer ', '')
    const user = Object.values(users).find(candidate => tokenOf(candidate) === token)
    return user ? HttpResponse.json(user) : problem(401, 'UNAUTHENTICATED')
  }),
]

export const server = setupServer(...handlers)

/** Arranca el servidor MSW para los tests de un fichero; un handler añadido con server.use dura un solo test. */
export function startApiServer(): void {
  beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
  afterEach(() => {
    server.resetHandlers()
    for (const key of Object.keys(users)) if (key.startsWith('NEW-')) delete users[key]
  })
  afterAll(() => server.close())
}
