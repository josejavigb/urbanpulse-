import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { saveSession } from '../session/storage'
import { server, startApiServer } from '../test/server'
import { ApiError, apiFetch, apiFetchWithStatus, fetchBlob, onUnauthorized } from './client'

startApiServer()

async function errorOf(promise: Promise<unknown>): Promise<ApiError> {
  try {
    await promise
  } catch (error) {
    if (error instanceof ApiError) return error
    throw error
  }
  throw new Error('La petición no ha fallado')
}

describe('apiFetchWithStatus', () => {
  it('un 202 devuelve su código y su cuerpo', async () => {
    server.use(http.post('*/api/v1/incidents/1/attachments', () => HttpResponse.json({ status: 'PENDING' }, { status: 202 })))

    expect(await apiFetchWithStatus('/api/v1/incidents/1/attachments', { method: 'POST' }))
      .toEqual({ status: 202, body: { status: 'PENDING' } })
  })
})

describe('apiFetch', () => {
  it('con sesión, manda el token en la cabecera Authorization', async () => {
    let authorization: string | null = null
    server.use(http.get('*/api/v1/categories', ({ request }) => {
      authorization = request.headers.get('Authorization')
      return HttpResponse.json([])
    }))
    saveSession('token-de-prueba', 3600)

    await apiFetch('/api/v1/categories')

    expect(authorization).toBe('Bearer token-de-prueba')
  })

  it('sin sesión, no manda la cabecera', async () => {
    let authorization: string | null = 'sin mirar'
    server.use(http.get('*/api/v1/categories', ({ request }) => {
      authorization = request.headers.get('Authorization')
      return HttpResponse.json([])
    }))

    await apiFetch('/api/v1/categories')

    expect(authorization).toBeNull()
  })

  it('manda las cabeceras que se le pasan, sin dejar pisar las suyas', async () => {
    let headers = new Headers()
    server.use(http.post('*/api/v1/incidents/1\\:split', ({ request }) => {
      headers = request.headers
      return HttpResponse.json({})
    }))
    saveSession('token-de-prueba', 3600)

    await apiFetch('/api/v1/incidents/1:split', { method: 'POST', body: {}, headers: { 'Idempotency-Key': 'clave', authorization: 'otro', 'content-type': 'text/plain' } })

    expect(headers.get('Idempotency-Key')).toBe('clave')
    expect(headers.get('Authorization')).toBe('Bearer token-de-prueba')
    expect(headers.get('Content-Type')).toBe('application/json')
  })

  it('convierte un ProblemDetail en ApiError con su code, errors[] y requestId', async () => {
    server.use(http.post('*/api/v1/auth/register', () => HttpResponse.json({
      status: 422, code: 'VALIDATION_ERROR', requestId: 'req-42',
      errors: [{ field: 'password', message: 'size must be between 8 and 2147483647' }],
    }, { status: 422 })))

    const error = await errorOf(apiFetch('/api/v1/auth/register', { method: 'POST', body: {} }))

    expect(error.status).toBe(422)
    expect(error.code).toBe('VALIDATION_ERROR')
    expect(error.errors).toEqual([{ field: 'password', message: 'size must be between 8 and 2147483647' }])
    expect(error.requestId).toBe('req-42')
  })

  it('una respuesta de error sin ProblemDetail da REQUEST_FAILED', async () => {
    server.use(http.get('*/api/v1/categories', () => new HttpResponse('<html>Bad gateway</html>', { status: 502 })))

    const error = await errorOf(apiFetch('/api/v1/categories'))

    expect(error.status).toBe(502)
    expect(error.code).toBe('REQUEST_FAILED')
  })

  it('un fallo de red da NETWORK_ERROR', async () => {
    server.use(http.get('*/api/v1/categories', () => HttpResponse.error()))

    const error = await errorOf(apiFetch('/api/v1/categories'))

    expect(error.code).toBe('NETWORK_ERROR')
  })

  it('un 401 con sesión avisa de que ha caducado; sin sesión, no', async () => {
    server.use(http.get('*/api/v1/users/me', () =>
      HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))
    const listener = vi.fn()
    const stop = onUnauthorized(listener)

    await errorOf(apiFetch('/api/v1/users/me'))
    expect(listener).not.toHaveBeenCalled()

    saveSession('token-caducado', 3600)
    await errorOf(apiFetch('/api/v1/users/me'))
    expect(listener).toHaveBeenCalledOnce()
    stop()
  })

  it('un 401 tardío de una sesión anterior no cierra la sesión nueva', async () => {
    let answer: (() => void) | null = null
    server.use(http.get('*/api/v1/users/me', () => new Promise<Response>(resolve => {
      answer = () => resolve(HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 }))
    })))
    const listener = vi.fn()
    const stop = onUnauthorized(listener)
    saveSession('token-antiguo', 3600)

    const pending = errorOf(apiFetch('/api/v1/users/me'))
    await vi.waitFor(() => expect(answer).not.toBeNull())
    saveSession('token-nuevo', 3600)
    answer!()
    await pending

    expect(listener).not.toHaveBeenCalled()
    stop()
  })
})

describe('fetchBlob', () => {
  it('descarga un fichero con el token, para mostrarlo en un <img>', async () => {
    let authorization: string | null = null
    server.use(http.get('*/api/v1/attachments/7/content', ({ request }) => {
      authorization = request.headers.get('Authorization')
      return new HttpResponse(new Uint8Array([137, 80, 78, 71]), { headers: { 'Content-Type': 'image/png' } })
    }))
    saveSession('token-de-prueba', 3600)

    const blob = await fetchBlob('/api/v1/attachments/7/content')

    expect(authorization).toBe('Bearer token-de-prueba')
    expect(blob.type).toBe('image/png')
    expect(blob.size).toBe(4)
  })
})
