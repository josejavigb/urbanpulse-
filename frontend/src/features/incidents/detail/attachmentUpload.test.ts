/// <reference types="node" />
import { File as NodeFile } from 'node:buffer'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { checkUpload, resetUploadKeys, uploadAttachment } from './attachmentUpload'
import { incident, problem } from './testFixtures'

startApiServer()
beforeEach(async () => {
  resetUploadKeys()
  // fetch/MSW usan las streams nativas de Node; la File y la FormData de jsdom no las implementan
  const nativeForm = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
  vi.stubGlobal('FormData', nativeForm.constructor); vi.stubGlobal('File', NodeFile)
})
afterEach(() => vi.unstubAllGlobals())

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const photo = { id: 8, incidentId: 42, uploaderId: 1, contentType: 'image/png', sizeBytes: 3, sha256: 'hash', createdAt: incident.createdAt }
/** Cada llamada crea otro objeto, como cuando la persona vuelve a elegir el archivo. */
const file = (name = 'foto.png', content = 'png', type = 'image/png') => new File([content], name, { type })
const added = () => HttpResponse.json(photo, { status: 201 })
const accepted = () => HttpResponse.json({ idempotencyKey: 'clave', status: 'PENDING' },
  { status: 202, headers: { Location: '/api/v1/incidents/42/attachment-uploads/clave' } })
const lost = () => HttpResponse.error()

/** Responde con cada respuesta en orden (después, 201) y devuelve las claves recibidas, una por POST. */
function mockUpload(...replies: (() => Response)[]) {
  const keys: (string | null)[] = []
  server.use(http.post('*/api/v1/incidents/:id/attachments', ({ request }) => {
    keys.push(request.headers.get('Idempotency-Key'))
    return (replies.shift() ?? added)()
  }))
  return keys
}
function mockCheck(reply: () => Response) {
  const keys: string[] = []
  server.use(http.get('*/api/v1/incidents/42/attachment-uploads/:key', ({ params }) => {
    keys.push(String(params.key))
    return reply()
  }))
  return keys
}
const state = (status: string, extra: Record<string, unknown> = {}) => () => HttpResponse.json({ idempotencyKey: 'clave', status, ...extra })

describe('Subida de un adjunto: la clave', () => {
  it('criterio 1: envía el archivo con un Idempotency-Key UUID v4 y un 201 es un adjunto añadido', async () => {
    const keys: (string | null)[] = []
    server.use(http.post('*/api/v1/incidents/42/attachments', async ({ request }) => {
      keys.push(request.headers.get('Idempotency-Key'))
      expect(((await request.formData()).get('file') as File).name).toBe('foto.png')
      return added()
    }))
    expect(await uploadAttachment(42, file())).toEqual({ kind: 'added', attachment: photo })
    expect(keys).toHaveLength(1)
    expect(keys[0]).toMatch(UUID_V4)
  })
  it('criterio 2: si la respuesta se pierde, no repite sola y el reintento lleva la misma clave', async () => {
    const keys = mockUpload(lost)
    await expect(uploadAttachment(42, file())).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
    expect(keys).toHaveLength(1)
    expect(await uploadAttachment(42, file())).toMatchObject({ kind: 'added' })
    expect(keys[0]).toMatch(UUID_V4)
    expect(keys[1]).toBe(keys[0])
  })
  it.each([
    ['otro nombre', 42, () => file('otra.png')],
    ['otro tamaño', 42, () => file('foto.png', 'png más grande')],
    ['otro tipo', 42, () => file('foto.png', 'png', 'image/jpeg')],
    ['otra incidencia', 43, () => file()],
  ] as const)('criterio 3: %s lleva otra clave y no pisa la del primero', async (_case, incidentId, other) => {
    const keys = mockUpload(lost, lost)
    await expect(uploadAttachment(42, file())).rejects.toThrow()
    await expect(uploadAttachment(incidentId, other())).rejects.toThrow()
    await uploadAttachment(42, file())
    expect(keys[1]).toMatch(UUID_V4)
    expect(keys[1]).not.toBe(keys[0])
    expect(keys[2]).toBe(keys[0])
  })
  it('criterio 3: el mismo archivo después de un 201 lleva una clave nueva', async () => {
    const keys = mockUpload()
    await uploadAttachment(42, file())
    await uploadAttachment(42, file())
    expect(keys[1]).toMatch(UUID_V4)
    expect(keys[1]).not.toBe(keys[0])
  })
  it('un 202 es pending, no un adjunto, y conserva la clave', async () => {
    const keys = mockUpload(accepted, accepted)
    expect(await uploadAttachment(42, file())).toEqual({ kind: 'pending' })
    expect(await uploadAttachment(42, file())).toEqual({ kind: 'pending' })
    expect(keys[0]).toMatch(UUID_V4)
    expect(keys[1]).toBe(keys[0])
  })
  it.each([
    [500, 'INTERNAL_ERROR'],
    [503, 'ATTACHMENT_STORAGE_UNAVAILABLE'],
    [409, 'IDEMPOTENCY_KEY_IN_PROGRESS'],
    // La sesión ha caducado: el servidor no ha hecho nada, y la subida anterior pudo guardarse
    [401, 'UNAUTHENTICATED'],
  ])('conserva la clave tras un %s %s', async (status, code) => {
    const keys = mockUpload(() => problem(status, code))
    await expect(uploadAttachment(42, file())).rejects.toMatchObject({ code })
    await uploadAttachment(42, file())
    expect(keys[0]).toMatch(UUID_V4)
    expect(keys[1]).toBe(keys[0])
  })
  it.each([
    [409, 'ATTACHMENT_UPLOAD_EXPIRED'],
    [404, 'ATTACHMENT_UPLOAD_NOT_FOUND'],
    [409, 'IDEMPOTENCY_KEY_REUSED'],
    [409, 'INCIDENT_NOT_ACCEPTING_ATTACHMENTS'],
    [413, 'PAYLOAD_TOO_LARGE'],
    [422, 'ATTACHMENT_TYPE_NOT_ALLOWED'],
    [422, 'ATTACHMENT_QUOTA_EXCEEDED'],
  ])('criterio 4: borra la clave tras un %s %s y el siguiente intento lleva otra', async (status, code) => {
    const keys = mockUpload(() => problem(status, code))
    await expect(uploadAttachment(42, file())).rejects.toMatchObject({ code })
    expect(keys).toHaveLength(1)
    await uploadAttachment(42, file())
    expect(keys[1]).toMatch(UUID_V4)
    expect(keys[1]).not.toBe(keys[0])
  })
})

describe('Subida de un adjunto: comprobar un 202', () => {
  it('criterio 5: AVAILABLE consulta con la misma clave, no reenvía el archivo y la siguiente subida lleva otra', async () => {
    const keys = mockUpload(accepted)
    const checked = mockCheck(state('AVAILABLE', { attachment: photo }))
    await uploadAttachment(42, file())
    expect(await checkUpload(42, file())).toEqual({ kind: 'added', attachment: photo })
    expect(checked).toEqual([keys[0]])
    expect(keys).toHaveLength(1)
    await uploadAttachment(42, file())
    expect(keys[1]).not.toBe(keys[0])
  })
  it('criterio 5: PENDING sigue pending, con la misma clave', async () => {
    const keys = mockUpload(accepted)
    const checked = mockCheck(state('PENDING'))
    await uploadAttachment(42, file())
    expect(await checkUpload(42, file())).toEqual({ kind: 'pending' })
    expect(await checkUpload(42, file())).toEqual({ kind: 'pending' })
    expect(checked).toEqual([keys[0], keys[0]])
    await uploadAttachment(42, file())
    expect(keys[1]).toBe(keys[0])
  })
  it('criterio 5: FAILED da ATTACHMENT_UPLOAD_FAILED y el reintento lleva la misma clave', async () => {
    const keys = mockUpload(accepted)
    mockCheck(state('FAILED', { code: 'ATTACHMENT_UPLOAD_FAILED' }))
    await uploadAttachment(42, file())
    await expect(checkUpload(42, file())).rejects.toMatchObject({ name: 'ApiError', code: 'ATTACHMENT_UPLOAD_FAILED' })
    await uploadAttachment(42, file())
    expect(keys[0]).toMatch(UUID_V4)
    expect(keys[1]).toBe(keys[0])
  })
  it.each([
    ['EXPIRED', state('EXPIRED'), 'ATTACHMENT_UPLOAD_EXPIRED'],
    ['404', () => problem(404, 'ATTACHMENT_UPLOAD_NOT_FOUND'), 'ATTACHMENT_UPLOAD_NOT_FOUND'],
  ] as const)('criterio 5: %s borra la clave y la siguiente subida lleva otra', async (_case, reply, code) => {
    const keys = mockUpload(accepted)
    mockCheck(reply)
    await uploadAttachment(42, file())
    await expect(checkUpload(42, file())).rejects.toMatchObject({ name: 'ApiError', code })
    await uploadAttachment(42, file())
    expect(keys[1]).toMatch(UUID_V4)
    expect(keys[1]).not.toBe(keys[0])
  })
})
