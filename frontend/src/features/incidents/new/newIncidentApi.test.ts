import { describe, expect, it } from 'vitest'
import { fieldOf, parseCoordinate, pointOf } from './newIncidentApi'

describe('parseCoordinate', () => {
  it.each([
    ['36,72', 90, 36.72],
    ['36.72', 90, 36.72],
    ['-4.42', 180, -4.42],
    [' -4,42 ', 180, -4.42],
    ['90', 90, 90],
    ['-180', 180, -180],
  ])('criterio 6: "%s" es válido', (text, max, expected) => {
    expect(parseCoordinate(text, max)).toBe(expected)
  })

  it.each([
    ['91', 90],
    ['-181', 180],
    ['abc', 90],
    ['', 90],
    ['1,2,3', 90],
    ['0x10', 90],
  ])('criterio 6: "%s" no es válido', (text, max) => {
    expect(parseCoordinate(text, max)).toBeUndefined()
  })
})

describe('pointOf', () => {
  it('criterio 6: devuelve el punto solo si las dos coordenadas son válidas', () => {
    expect(pointOf({ latitude: '36,72', longitude: '-4.42' })).toEqual([36.72, -4.42])
    expect(pointOf({ latitude: '36,72', longitude: '' })).toBeUndefined()
    expect(pointOf({ latitude: '91', longitude: '-4.42' })).toBeUndefined()
  })
})

describe('fieldOf', () => {
  it.each([
    ['title', 'title'],
    ['description', 'description'],
    ['categoryId', 'categoryId'],
    ['latitude', 'location'],
    ['longitude', 'location'],
    ['locationSource', 'location'],
    ['accuracyMeters', 'location'],
    ['accuracyConsistentWithLocationSource', 'location'],
  ])('criterio 10: el campo "%s" del servidor corresponde a "%s"', (field, expected) => {
    expect(fieldOf(field)).toBe(expected)
  })

  it.each(['other', null])('criterio 10: el campo %s no se puede colocar', field => {
    expect(fieldOf(field)).toBeUndefined()
  })
})
