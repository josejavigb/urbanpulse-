import { act, renderHook, waitFor } from '@testing-library/react'
import { File as NodeFile } from 'node:buffer'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { resetUploadKeys } from './attachmentUpload'
import { useInterventionDraft } from './useInterventionDraft'
import { problem } from './testFixtures'

startApiServer()
beforeEach(async () => {
  resetUploadKeys()
  // Igual que las pruebas de adjuntos existentes: fetch/MSW requieren streams nativas de Node.
  const nativeForm = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
  vi.stubGlobal('FormData', nativeForm.constructor); vi.stubGlobal('File', NodeFile)
})
afterEach(() => vi.unstubAllGlobals())
const png = () => new File(['png'], 'visita.png', { type: 'image/png' })
describe('Borrador de intervención', () => {
  it.each([
    { status: 503, code: 'ATTACHMENT_STORAGE_UNAVAILABLE', uncertain: false },
    { status: 503, code: 'INTERNAL_ERROR', uncertain: true },
    { status: 500, code: 'ATTACHMENT_STORAGE_UNAVAILABLE', uncertain: true },
  ])('regression: distingue el rechazo confirmado del almacén de un resultado desconocido ($status/$code)', async ({ status, code, uncertain }) => {
    const comment = vi.fn(() => HttpResponse.json({ id: 8 }, { status: 201 }))
    const upload = vi.fn(() => problem(status, code))
    server.use(http.post('*/api/v1/incidents/42/comments', comment), http.post('*/api/v1/incidents/42/attachments', upload))
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, vi.fn()))
    act(() => { result.current.changeText('Visita confirmada'); result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(result.current.commentSaved).toBe(true)
    expect(result.current.text).toBe('')
    expect(result.current.file?.name).toBe('visita.png')
    expect(result.current.uncertain).toBe(uncertain)
    expect(comment).toHaveBeenCalledTimes(1)
    expect(upload).toHaveBeenCalledTimes(1)
  })
  it('regression: el código del almacén en un comentario no confirma el resultado de ese POST', async () => {
    const upload = vi.fn(() => HttpResponse.json({ id: 9 }, { status: 201 }))
    server.use(http.post('*/api/v1/incidents/42/comments', () => problem(503, 'ATTACHMENT_STORAGE_UNAVAILABLE')),
      http.post('*/api/v1/incidents/42/attachments', upload))
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, vi.fn()))
    act(() => { result.current.changeText('Nota pendiente'); result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(result.current.uncertain).toBe(true)
    expect(result.current.text).toBe('Nota pendiente')
    expect(result.current.file?.name).toBe('visita.png')
    expect(upload).not.toHaveBeenCalled()
  })
  it.each(['text', 'file', 'both'])('guarda %s sin transición y limpia solo lo confirmado', async kind => {
    const calls: string[] = []
    server.use(http.post('*/api/v1/incidents/42/comments', async ({ request }) => {
      calls.push('comment'); expect(await request.json()).toEqual({ body: 'Falta una pieza' })
      return HttpResponse.json({ id: 8 }, { status: 201 })
    }), http.post('*/api/v1/incidents/42/attachments', async ({ request }) => {
      calls.push('file'); expect((await request.formData()).get('file')).toBeTruthy()
      return HttpResponse.json({ id: 9 }, { status: 201 })
    }))
    const changed = vi.fn()
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, changed))
    act(() => { if (kind !== 'file') result.current.changeText('Falta una pieza'); if (kind !== 'text') result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(calls).toEqual(kind === 'both' ? ['comment', 'file'] : kind === 'text' ? ['comment'] : ['file'])
    expect(result.current.hasDraft).toBe(false)
    expect(result.current.message).toMatch(/guardada/)
    expect(changed).toHaveBeenCalledTimes(1)
  })
  it.each(['empty', 'text', 'mime', 'zero', 'size'])('valida %s antes de enviar', async kind => {
    const post = vi.fn(() => HttpResponse.json({ id: 1 }))
    server.use(http.post('*/api/v1/incidents/42/:section', post))
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, vi.fn()))
    act(() => {
      if (kind === 'text') result.current.changeText('x'.repeat(2001))
      if (kind === 'mime') result.current.changeFile(new File(['x'], 'x.exe', { type: 'application/octet-stream' }))
      if (kind === 'zero') result.current.changeFile(new File([], 'x.png', { type: 'image/png' }))
      if (kind === 'size') {
        const file = png(); Object.defineProperty(file, 'size', { value: 20 * 1024 * 1024 + 1 }); result.current.changeFile(file)
      }
    })
    await act(async () => { await result.current.save() })
    expect(result.current.validation).toBeTruthy()
    expect(post).not.toHaveBeenCalled()
  })
  it('comentario fallido conserva ambos campos y no sube archivo', async () => {
    const upload = vi.fn(() => HttpResponse.json({ id: 9 }))
    server.use(http.post('*/api/v1/incidents/42/comments', () => problem(422, 'VALIDATION_ERROR')),
      http.post('*/api/v1/incidents/42/attachments', upload))
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, vi.fn()))
    act(() => { result.current.changeText('Nota'); result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(result.current.text).toBe('Nota')
    expect(result.current.file?.name).toBe('visita.png')
    expect(upload).not.toHaveBeenCalled()
  })
  it('éxito parcial reintenta solo archivo y conserva el comentario confirmado', async () => {
    let fail = true
    const comment = vi.fn(() => HttpResponse.json({ id: 8 }, { status: 201 }))
    const upload = vi.fn(() => fail ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json({ id: 9 }, { status: 201 }))
    server.use(http.post('*/api/v1/incidents/42/comments', comment), http.post('*/api/v1/incidents/42/attachments', upload))
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, vi.fn()))
    act(() => { result.current.changeText('Nota'); result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(result.current.commentSaved).toBe(true)
    expect(result.current.text).toBe('')
    expect(result.current.file).toBeTruthy()
    fail = false
    await act(async () => { await result.current.save() })
    expect(comment).toHaveBeenCalledTimes(1)
    expect(upload).toHaveBeenCalledTimes(2)
    expect(result.current.hasDraft).toBe(false)
  })
  it('resultado desconocido avisa y nunca reenvía automáticamente', async () => {
    const comment = vi.fn(() => HttpResponse.error())
    server.use(http.post('*/api/v1/incidents/42/comments', comment))
    const { result } = renderHook(() => useInterventionDraft(42, 3, true, vi.fn()))
    act(() => result.current.changeText('Nota'))
    await act(async () => { await result.current.save() })
    expect(result.current.uncertain).toBe(true)
    expect(result.current.text).toBe('Nota')
    expect(comment).toHaveBeenCalledTimes(1)
  })
  it.each(['user', 'incident', 'allowed', 'unmount'])('no inicia archivo tras cambiar %s durante el comentario', async change => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const started = vi.fn()
    const upload = vi.fn(() => HttpResponse.json({ id: 9 }))
    server.use(http.post('*/api/v1/incidents/42/comments', async () => { started(); await pending; return HttpResponse.json({ id: 8 }, { status: 201 }) }),
      http.post('*/api/v1/incidents/42/attachments', upload))
    const changed = vi.fn()
    const { result, rerender, unmount } = renderHook(({ id, user, allowed }) => useInterventionDraft(id, user, allowed, changed),
      { initialProps: { id: 42, user: 3, allowed: true } })
    act(() => { result.current.changeText('Nota'); result.current.changeFile(png()) })
    let saving!: Promise<void>
    act(() => { saving = result.current.save() })
    await waitFor(() => expect(started).toHaveBeenCalled())
    if (change === 'unmount') unmount()
    else rerender({ id: change === 'incident' ? 43 : 42, user: change === 'user' ? 4 : 3, allowed: change !== 'allowed' })
    await act(async () => { release(); await saving })
    expect(upload).not.toHaveBeenCalled()
    if (change === 'allowed') {
      expect(result.current.commentSaved).toBe(true)
      expect(result.current.file).toBeTruthy()
    } else expect(changed).not.toHaveBeenCalled()
  })
  it('rechaza doble envío y no envía sin asignación confirmada', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const comment = vi.fn(async () => { await pending; return HttpResponse.json({ id: 8 }) })
    server.use(http.post('*/api/v1/incidents/42/comments', comment))
    const { result, rerender } = renderHook(({ allowed }) => useInterventionDraft(42, 3, allowed, vi.fn()), { initialProps: { allowed: false } })
    act(() => result.current.changeText('Nota'))
    await act(async () => { await result.current.save() })
    expect(comment).not.toHaveBeenCalled()
    rerender({ allowed: true })
    let saving!: Promise<void>
    act(() => { saving = result.current.save(); void result.current.save() })
    await waitFor(() => expect(comment).toHaveBeenCalledTimes(1))
    await act(async () => { release(); await saving })
    expect(comment).toHaveBeenCalledTimes(1)
  })
  it('un refresco durante un comentario sin archivo conserva su éxito y permite una nueva visita', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const started = vi.fn()
    server.use(http.post('*/api/v1/incidents/42/comments', async () => { started(); await pending; return HttpResponse.json({ id: 8 }) }))
    const { result, rerender } = renderHook(({ allowed }) => useInterventionDraft(42, 3, allowed, vi.fn()), { initialProps: { allowed: true } })
    act(() => result.current.changeText('Primera visita'))
    let saving!: Promise<void>
    act(() => { saving = result.current.save() })
    await waitFor(() => expect(started).toHaveBeenCalled())
    rerender({ allowed: false })
    await act(async () => { release(); await saving })
    rerender({ allowed: true })
    act(() => result.current.changeText('Segunda visita'))
    expect(result.current.text).toBe('Segunda visita')
    expect(result.current.commentSaved).toBe(false)
  })
})

describe('Borrador de intervención: evidencia con Idempotency-Key (spec frontend/024)', () => {
  const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
  const added = () => HttpResponse.json({ id: 9 }, { status: 201 })
  const accepted = () => HttpResponse.json({ idempotencyKey: 'clave', status: 'PENDING' }, { status: 202 })

  /** Las subidas responden en orden (después, 201); las consultas, con el estado que diga state.status. */
  function mockApi(...replies: (() => Response)[]) {
    const seen = { keys: [] as (string | null)[], commentKeys: [] as (string | null)[], checked: [] as string[], status: 'PENDING' }
    server.use(http.post('*/api/v1/incidents/42/comments', ({ request }) => {
      seen.commentKeys.push(request.headers.get('Idempotency-Key'))
      return HttpResponse.json({ id: 8 }, { status: 201 })
    }), http.post('*/api/v1/incidents/42/attachments', ({ request }) => {
      seen.keys.push(request.headers.get('Idempotency-Key'))
      return (replies.shift() ?? added)()
    }), http.get('*/api/v1/incidents/42/attachment-uploads/:key', ({ params }) => {
      seen.checked.push(String(params.key))
      return HttpResponse.json({ idempotencyKey: params.key, status: seen.status, ...(seen.status === 'AVAILABLE' ? { attachment: { id: 9 } } : {}) })
    }))
    return seen
  }
  function draft(changed = vi.fn()) {
    const hook = renderHook(() => useInterventionDraft(42, 3, true, changed))
    return { ...hook, changed }
  }

  it.each([
    ['respuesta perdida', () => HttpResponse.error()],
    ['500', () => problem(500, 'INTERNAL_ERROR')],
    ['envío en curso', () => problem(409, 'IDEMPOTENCY_KEY_IN_PROGRESS')],
  ] as const)('criterios 2 y 9: %s en la evidencia no es un resultado incierto y se reintenta con la misma clave', async (_case, reply) => {
    const seen = mockApi(reply)
    const { result } = draft()
    act(() => { result.current.changeText('Visita'); result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(result.current.error).toBeTruthy()
    expect(result.current.uncertain).toBe(false)
    expect(result.current.file?.name).toBe('visita.png')
    expect(result.current.message).not.toMatch(/guardada/)
    expect(seen.keys).toHaveLength(1)
    await act(async () => { await result.current.save() })
    expect(result.current.hasDraft).toBe(false)
    expect(seen.keys[0]).toMatch(UUID_V4)
    expect(seen.keys[1]).toBe(seen.keys[0])
    expect(seen.commentKeys).toEqual([null])
  })
  it('criterios 5 y 9: un 202 deja la evidencia pendiente y check() la confirma sin reenviar nada', async () => {
    const seen = mockApi(accepted)
    const { result, changed } = draft()
    act(() => { result.current.changeText('Visita'); result.current.changeFile(png()) })
    await act(async () => { await result.current.save() })
    expect(result.current.pending).toBe(true)
    expect(result.current.uncertain).toBe(false)
    expect(result.current.file?.name).toBe('visita.png')
    expect(result.current.message ?? '').not.toMatch(/Intervención guardada|Archivo añadido/)
    expect(seen.checked).toEqual([])

    await act(async () => { await result.current.check() })
    expect(result.current.pending).toBe(true)

    seen.status = 'AVAILABLE'
    changed.mockClear()
    await act(async () => { await result.current.check() })
    expect(result.current.pending).toBe(false)
    expect(result.current.file).toBeUndefined()
    expect(result.current.hasDraft).toBe(false)
    expect(changed).toHaveBeenCalledTimes(1)
    expect(seen.checked).toEqual([seen.keys[0], seen.keys[0]])
    expect(seen.keys).toHaveLength(1)
    expect(seen.commentKeys).toHaveLength(1)
  })
  it.each([
    { status: 'FAILED', code: 'ATTACHMENT_UPLOAD_FAILED', sameKey: true },
    { status: 'EXPIRED', code: 'ATTACHMENT_UPLOAD_EXPIRED', sameKey: false },
  ])('criterio 5: check() con $status pide volver a intentarlo (misma clave: $sameKey)', async ({ status, code, sameKey }) => {
    const seen = mockApi(accepted)
    const { result } = draft()
    act(() => result.current.changeFile(png()))
    await act(async () => { await result.current.save() })
    seen.status = status
    await act(async () => { await result.current.check() })
    expect(result.current.pending).toBe(false)
    expect(result.current.error).toMatchObject({ code })
    expect(result.current.uncertain).toBe(false)
    expect(result.current.file?.name).toBe('visita.png')
    await act(async () => { await result.current.save() })
    expect(seen.keys[1]).toMatch(UUID_V4)
    expect(seen.keys[1] === seen.keys[0]).toBe(sameKey)
    expect(result.current.hasDraft).toBe(false)
  })
})
