import { describe, expect, it } from 'vitest'
import type { paths } from './generated/api'
import type { paths as auditPaths } from './generated/audit'

// Si los tipos no se generan desde docs/api/openapi.json, este fichero no compila (spec frontend/001, criterio 14)
describe('tipos generados de la API', () => {
  it('incluyen las rutas del contrato', () => {
    const login: keyof paths = '/api/v1/auth/login'
    expect(login).toBe('/api/v1/auth/login')
  })

  // Lo mismo con services/audit/docs/openapi.json (spec frontend/022, criterio 30)
  it('incluyen las rutas del contrato del servicio de auditoría', () => {
    const events: keyof auditPaths = '/api/v1/audit-events'
    expect(events).toBe('/api/v1/audit-events')
  })
})
