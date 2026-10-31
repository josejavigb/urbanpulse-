import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { after, before, describe, it } from 'node:test'
import { ApiError, createApi } from './api.mjs'

// Una API de mentira con node:http, para probar el cliente sin el backend
const seen = []
let server
let api

before(async () => {
  server = createServer((request, response) => {
    let body = ''
    request.on('data', chunk => { body += chunk })
    request.on('end', () => {
      seen.push({ method: request.method, url: request.url, headers: request.headers, body })
      const reply = (status, json) => {
        response.writeHead(status, { 'Content-Type': 'application/json' })
        response.end(json === undefined ? '' : JSON.stringify(json))
      }
      if (request.url === '/api/v1/auth/register') return reply(409, { status: 409, code: 'EMAIL_ALREADY_REGISTERED' })
      if (request.url === '/api/v1/auth/login') return reply(200, { accessToken: 'token-ana', expiresInSeconds: 3600 })
      if (request.url === '/api/v1/incidents/5:validate') return reply(409, { status: 409, code: 'INVALID_STATUS_TRANSITION' })
      if (request.url === '/api/v1/incidents/5/attachments') return reply(201, { id: 1 })
      if (request.url === '/api/v1/roto') { response.writeHead(502); return response.end('<html>Bad gateway</html>') }
      return reply(200, [{ id: 1, name: 'Alumbrado público', active: true }, { id: 2, name: 'Vieja', active: false }])
    })
  })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  api = createApi(`http://127.0.0.1:${server.address().port}`)
})

after(() => server.close())

describe('cliente de la API', () => {
  it('manda el token en la cabecera Authorization', async () => {
    await api.request('GET', '/api/v1/categories', { token: 'abc' })
    assert.equal(seen.at(-1).headers.authorization, 'Bearer abc')
  })

  it('un error lleva el code de su ProblemDetail, o REQUEST_FAILED si no lo hay', async () => {
    await assert.rejects(api.request('POST', '/api/v1/incidents/5:validate', { body: { reason: 'x' } }),
      error => error instanceof ApiError && error.status === 409 && error.code === 'INVALID_STATUS_TRANSITION')
    await assert.rejects(api.request('GET', '/api/v1/roto'),
      error => error instanceof ApiError && error.status === 502 && error.code === 'REQUEST_FAILED')
  })

  it('si el ciudadano ya existe (409), entra en lugar de fallar (criterio 6)', async () => {
    const token = await api.registerOrLogin({ fullName: 'Ana', email: 'ana@example.com', password: 'urbanpulse-demo' })
    assert.equal(token, 'token-ana')
    assert.deepEqual(seen.slice(-2).map(call => call.url), ['/api/v1/auth/register', '/api/v1/auth/login'])
  })

  it('solo devuelve las categorías activas', async () => {
    assert.deepEqual((await api.activeCategories()).map(category => category.id), [1])
  })

  it('sube la foto en multipart con el campo file', async () => {
    await api.upload('abc', 5, Buffer.from([0x89, 0x50, 0x4e, 0x47]))
    const call = seen.at(-1)
    assert.match(call.headers['content-type'], /^multipart\/form-data; boundary=/)
    assert.match(call.body, /name="file"; filename="foto.png"/)
    assert.match(call.body, /Content-Type: image\/png/)
  })

  it('sin respuesta del servidor, NETWORK_ERROR', async () => {
    const closed = createApi('http://127.0.0.1:1')
    await assert.rejects(closed.request('GET', '/api/v1/categories'), error => error.code === 'NETWORK_ERROR')
  })
})
