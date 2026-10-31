import { describe, expect, it } from 'vitest'
import type { paths } from './generated/api'

// Si los tipos no se generan desde docs/api/openapi.json, este fichero no compila (spec frontend/001, criterio 14)
describe('tipos generados de la API', () => {
  it('incluyen las rutas del contrato', () => {
    const login: keyof paths = '/api/v1/auth/login'
    expect(login).toBe('/api/v1/auth/login')
  })
})
