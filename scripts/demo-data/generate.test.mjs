import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { main } from './generate.mjs'

function capture() {
  const out = []
  return { out, log: line => out.push(line), error: line => out.push(line) }
}

describe('punto de entrada', () => {
  it('sin backend, lo dice y termina con 1 sin crear nada (criterio 9)', async () => {
    const io = capture()
    const calls = []
    const fetchImpl = async (url, init) => { calls.push([init?.method, url]); throw new TypeError('fetch failed') }
    assert.equal(await main(['--base-url', 'http://127.0.0.1:1'], { ...io, fetchImpl }), 1)
    assert.deepEqual(calls, [['GET', 'http://127.0.0.1:1/api/v1/categories']])
    assert.match(io.out.join('\n'), /No responde el backend/)
  })

  it('sin categorías activas, lo dice y termina con 1 sin crear nada', async () => {
    const io = capture()
    const calls = []
    const fetchImpl = async (url, init) => {
      calls.push(url)
      return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } })
    }
    assert.equal(await main([], { ...io, fetchImpl }), 1)
    assert.equal(calls.length, 1)
    assert.match(io.out.join('\n'), /No hay categorías activas/)
  })

  it('--help enseña la ayuda y no llama a la API (criterio 8)', async () => {
    const io = capture()
    const fetchImpl = async () => assert.fail('no debería llamar a la API')
    assert.equal(await main(['--help'], { ...io, fetchImpl }), 0)
    assert.match(io.out.join('\n'), /--incidents <n>/)
  })

  it('un parámetro no válido termina con 2 y no llama a la API (criterio 8)', async () => {
    const io = capture()
    const fetchImpl = async () => assert.fail('no debería llamar a la API')
    assert.equal(await main(['--incidents', 'muchas'], { ...io, fetchImpl }), 2)
    assert.match(io.out.join('\n'), /--incidents tiene que ser un número entero/)
  })
})
