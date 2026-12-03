import { act, renderHook, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { useTechnicianAssignment } from './useTechnicianAssignment'
import { problem } from './testFixtures'

startApiServer()
const assignment = { id: 8, technicianId: 3, departmentId: 7, endedAt: null }
describe('Asignación de la ficha técnica', () => {
  it.each([
    { items: [assignment], expected: 'own' },
    { items: [{ ...assignment, technicianId: 4 }], expected: 'other' },
    { items: [{ ...assignment, technicianId: null }], expected: 'other' },
    { items: [{ ...assignment, endedAt: '2026-12-01T10:00:00Z' }], expected: 'other' },
    { items: [], expected: 'other' },
  ])('solo habilita la asignación activa propia: $expected ($items)', async ({ items, expected }) => {
    const calls = vi.fn(({ request }: { request: Request }) => {
      expect(new URL(request.url).search).toBe('?pageSize=1')
      return HttpResponse.json({ items, nextPageToken: 'no-recorrer' })
    })
    server.use(http.get('*/api/v1/incidents/42/assignments', calls))
    const { result } = renderHook(() => useTechnicianAssignment(42, 3, true, 0))
    await waitFor(() => expect(result.current.status).toBe(expected))
    expect(calls).toHaveBeenCalledTimes(1)
  })
  it.each([401, 403, 404, 500])('error %s no habilita ni se confunde con asignación ajena; reintenta', async status => {
    let fail = true
    const code = status === 401 ? 'UNAUTHENTICATED' : status === 403 ? 'FORBIDDEN' : status === 404 ? 'INCIDENT_NOT_FOUND' : 'INTERNAL_ERROR'
    server.use(http.get('*/api/v1/incidents/42/assignments', () => fail ? problem(status, code) : HttpResponse.json({ items: [assignment] })))
    const { result } = renderHook(() => useTechnicianAssignment(42, 3, true, 0))
    await waitFor(() => expect(result.current.status).toBe('error'))
    expect(result.current.error).toBeTruthy()
    fail = false
    act(() => result.current.retry())
    expect(result.current.status).toBe('loading')
    await waitFor(() => expect(result.current.status).toBe('own'))
  })
  it('no consulta con detalle sin validar; al refrescar retira la elegibilidad y consulta tras validarlo', async () => {
    const calls = vi.fn(() => HttpResponse.json({ items: [assignment] }))
    server.use(http.get('*/api/v1/incidents/42/assignments', calls))
    const { result, rerender } = renderHook(({ enabled, revision }) => useTechnicianAssignment(42, 3, enabled, revision),
      { initialProps: { enabled: false, revision: 0 } })
    expect(result.current.status).toBe('unavailable')
    expect(calls).not.toHaveBeenCalled()
    rerender({ enabled: true, revision: 0 })
    await waitFor(() => expect(result.current.status).toBe('own'))
    rerender({ enabled: false, revision: 1 })
    expect(result.current.status).toBe('unavailable')
    expect(calls).toHaveBeenCalledTimes(1)
    rerender({ enabled: true, revision: 1 })
    await waitFor(() => expect(calls).toHaveBeenCalledTimes(2))
    await waitFor(() => expect(result.current.status).toBe('own'))
  })
  it('una respuesta de otra identidad/incidencia no habilita la actual', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const started = vi.fn()
    const aborted = vi.fn()
    server.use(http.get('*/api/v1/incidents/42/assignments', async ({ request }) => {
      request.signal.addEventListener('abort', aborted); started(); await pending
      return HttpResponse.json({ items: [assignment] })
    }), http.get('*/api/v1/incidents/43/assignments', () => HttpResponse.json({ items: [{ ...assignment, technicianId: 3 }] })))
    const { result, rerender } = renderHook(({ id, user }) => useTechnicianAssignment(id, user, true, 0), { initialProps: { id: 42, user: 3 } })
    await waitFor(() => expect(started).toHaveBeenCalled())
    rerender({ id: 43, user: 4 })
    await waitFor(() => expect(result.current.status).toBe('other'))
    expect(aborted).toHaveBeenCalled()
    await act(async () => { release(); await pending })
    expect(result.current.status).toBe('other')
  })
})
