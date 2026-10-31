import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { ArgsError, DEFAULTS, readArgs } from './args.mjs'

describe('parámetros (criterio 8)', () => {
  it('sin parámetros, los valores por defecto', () => {
    assert.deepEqual(readArgs([]), { help: false, ...DEFAULTS })
  })

  it('lee todos los parámetros', () => {
    assert.deepEqual(
      readArgs(['--base-url', 'http://otro:9090/', '--incidents', '50', '--citizens', '20', '--seed', '7', '--concurrency', '2']),
      { help: false, baseUrl: 'http://otro:9090', incidents: 50, citizens: 20, seed: 7, concurrency: 2 })
  })

  it('--help pide la ayuda', () => {
    assert.deepEqual(readArgs(['--help']), { help: true })
  })

  it('dice en español qué parámetro no conoce o a cuál le falta el valor', () => {
    assert.throws(() => readArgs(['--incidentes', '5']), { message: 'Parámetro desconocido: --incidentes' })
    assert.throws(() => readArgs(['--incidents']), { message: 'Falta el valor de --incidents' })
  })

  for (const [args, why] of [
    [['--incidentes', '5'], 'parámetro desconocido'],
    [['--incidents', 'muchas'], 'no es un número'],
    [['--incidents', '0'], 'menos de 1'],
    [['--concurrency', '100'], 'más de 64'],
    [['--base-url', 'localhost:8080'], 'URL sin http'],
    [['--base-url', 'http://localhost:8080 x'], 'URL con espacios'],
    [['--base-url', 'http://host/api?x=1'], 'URL con consulta'],
    [['200'], 'valor sin su parámetro'],
  ]) {
    it(`rechaza: ${why}`, () => assert.throws(() => readArgs(args), ArgsError))
  }
})
