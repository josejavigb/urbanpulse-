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

  it('si un departamento de una categoría activa no tiene técnicos, lo dice y termina con 1 sin registrar ciudadanos (spec lifecycle/010)', async () => {
    const io = capture()
    const calls = []
    const json = body => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    const fetchImpl = async (url, init) => {
      const path = new URL(url).pathname
      calls.push([init?.method, path, init?.headers?.Authorization])
      if (path === '/api/v1/categories') {
        return json([{ id: 1, name: 'Alumbrado público', departmentId: 2, active: true },
          { id: 2, name: 'Parques y jardines', departmentId: 5, active: true },
          { id: 3, name: 'Arbolado', departmentId: 5, active: true }])
      }
      if (path === '/api/v1/auth/login') return json({ accessToken: `token-${JSON.parse(init.body).email}` })
      if (path === '/api/v1/users/me') return json({ id: 1, role: 'TECHNICIAN', departments: [{ id: 2, name: 'Alumbrado público' }] })
      return assert.fail(`no debería llamar a ${init?.method} ${path}`)
    }

    assert.equal(await main([], { ...io, fetchImpl }), 1)

    const me = calls.filter(([, path]) => path === '/api/v1/users/me')
    assert.equal(me.length, 9, 'lee los departamentos de cada técnico')
    assert.ok(me.every(([method, , authorization]) => method === 'GET' && authorization?.startsWith('Bearer token-tecnico')))
    assert.ok(!calls.some(([, path]) => path === '/api/v1/auth/register'), 'no registra ciudadanos')
    assert.match(io.out.join('\n'), /El departamento 5 .*no tiene técnicos/)
    assert.equal(io.out.filter(line => line.includes('El departamento 5')).length, 1, 'una línea por departamento')
    assert.match(io.out.join('\n'), /«Parques y jardines», «Arbolado»/)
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
