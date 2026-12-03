import { describe, expect, it } from 'vitest'
import { myIncidentsPath } from './myIncidentsApi'

describe('myIncidentsPath', () => {
  it('conserva la consulta histórica con criterios predeterminados', () => {
    expect(myIncidentsPath({})).toBe('/api/v1/incidents?reporter=me')
    expect(myIncidentsPath({ sort: 'createdAtDesc' })).toBe('/api/v1/incidents?reporter=me')
  })

  it('serializa cada criterio de forma independiente', () => {
    expect(myIncidentsPath({ status: 'REPORTED' })).toBe('/api/v1/incidents?reporter=me&status=REPORTED')
    expect(myIncidentsPath({ categoryId: 7 })).toBe('/api/v1/incidents?reporter=me&categoryId=7')
    expect(myIncidentsPath({ sort: 'createdAtAsc' })).toBe('/api/v1/incidents?reporter=me&sort=createdAtAsc')
  })

  it('combina los criterios activos y deja la paginación al hook de lista', () => {
    expect(myIncidentsPath({ categoryId: 7, sort: 'createdAtAsc', status: 'IN_PROGRESS' }))
      .toBe('/api/v1/incidents?reporter=me&status=IN_PROGRESS&categoryId=7&sort=createdAtAsc')
  })
})
