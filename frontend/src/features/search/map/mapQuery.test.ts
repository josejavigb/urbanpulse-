import { describe, expect, it } from 'vitest'
import {
  checkBounds, MALAGA_VIEW, selectedFromParams, viewFromParams, withViewAndSelection,
} from './mapQuery'

describe('zona y selección del mapa en la URL (spec frontend/018)', () => {
  it('lee la zona de la URL y redondea el zoom', () => {
    expect(viewFromParams(new URLSearchParams('lat=36.73&lng=-4.41&zoom=15.6'))).toEqual({ lat: 36.73, lng: -4.41, zoom: 16 })
  })

  it.each(['', 'lat=36.7&lng=-4.4', 'lat=abc&lng=-4.4&zoom=14', 'lat=95&lng=-4.4&zoom=14', 'lat=36.7&lng=-4.4&zoom=40'])(
    'sin una zona válida (%s) abre en Málaga', query => {
      expect(viewFromParams(new URLSearchParams(query))).toEqual(MALAGA_VIEW)
    })

  it('solo acepta un id positivo como selección', () => {
    expect(selectedFromParams(new URLSearchParams('selected=42'))).toBe(42)
    expect(selectedFromParams(new URLSearchParams('selected=0'))).toBeUndefined()
    expect(selectedFromParams(new URLSearchParams('selected=x'))).toBeUndefined()
  })

  it('añade zona y selección a los filtros sin tocarlos', () => {
    const params = withViewAndSelection(new URLSearchParams('statuses=VALIDATED'), { lat: 36.7, lng: -4.4, zoom: 14 }, 7)
    expect(params.toString()).toBe('statuses=VALIDATED&lat=36.70000&lng=-4.40000&zoom=14&selected=7')
    expect(withViewAndSelection(new URLSearchParams(), MALAGA_VIEW).has('selected')).toBe(false)
  })

  it('distingue una zona consultable, una demasiado grande y un mapa sin tamaño (decisión 2)', () => {
    expect(checkBounds({ minLatitude: 36.7, maxLatitude: 37.1, minLongitude: -4.5, maxLongitude: -4.1 })).toBe('ok')
    expect(checkBounds({ minLatitude: 36.7, maxLatitude: 37.21, minLongitude: -4.5, maxLongitude: -4.4 })).toBe('too-large')
    expect(checkBounds({ minLatitude: 36.7, maxLatitude: 36.8, minLongitude: -4.6, maxLongitude: -4.0 })).toBe('too-large')
    expect(checkBounds({ minLatitude: 36.72, maxLatitude: 36.72, minLongitude: -4.42, maxLongitude: -4.42 })).toBe('no-size')
  })
})
