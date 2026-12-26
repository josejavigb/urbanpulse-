import { act, renderHook, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../test/server'
import { useAvailableActions } from './useAvailableActions'

startApiServer()

const failure = () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })

// available-actions de la incidencia 42 con lo que diga answer() en cada petición
function respond(answer: () => Response) {
  const calls = vi.fn(answer)
  server.use(http.get('*/api/v1/incidents/42/available-actions', calls))
  return calls
}

const mount = (enabled = true) => renderHook(props => useAvailableActions(props.id, props.revision, props.enabled),
  { initialProps: { id: 42, revision: 0, enabled } })

describe('useAvailableActions (spec lifecycle/023)', () => {
  it('no pide nada con el detalle sin validar; al validarlo entrega la respuesta del servidor', async () => {
    const calls = respond(() => HttpResponse.json({ actions: ['START'], canContribute: false }))
    const { result, rerender } = mount(false)
    expect(result.current).toMatchObject({ status: 'loading', actions: [], canContribute: undefined })
    expect(calls).not.toHaveBeenCalled()

    rerender({ id: 42, revision: 0, enabled: true })

    await waitFor(() => expect(result.current.status).toBe('ready'))
    expect(result.current).toMatchObject({ actions: ['START'], canContribute: false })
  })

  it('al refrescar conserva lo anterior como cargando y vuelve a pedir', async () => {
    let actions = ['START']
    const calls = respond(() => HttpResponse.json({ actions, canContribute: true }))
    const { result, rerender } = mount()
    await waitFor(() => expect(result.current.status).toBe('ready'))

    actions = ['RESOLVE']
    rerender({ id: 42, revision: 1, enabled: false })
    expect(result.current).toMatchObject({ status: 'loading', actions: ['START'], canContribute: true })
    expect(calls).toHaveBeenCalledTimes(1)
    rerender({ id: 42, revision: 1, enabled: true })
    expect(result.current).toMatchObject({ status: 'loading', actions: ['START'] })

    await waitFor(() => expect(result.current).toMatchObject({ status: 'ready', actions: ['RESOLVE'] }))
    expect(calls).toHaveBeenCalledTimes(2)
  })

  it('si falla no ofrece las acciones anteriores, y se puede reintentar', async () => {
    let fail = false
    respond(() => fail ? failure() : HttpResponse.json({ actions: ['CLOSE'], canContribute: true }))
    const { result, rerender } = mount()
    await waitFor(() => expect(result.current.status).toBe('ready'))

    fail = true
    rerender({ id: 42, revision: 1, enabled: true })
    await waitFor(() => expect(result.current.status).toBe('error'))
    expect(result.current).toMatchObject({ actions: [], canContribute: undefined })
    expect(result.current.error).toBeTruthy()

    fail = false
    act(() => result.current.retry())
    expect(result.current.status).toBe('loading')
    await waitFor(() => expect(result.current).toMatchObject({ status: 'ready', actions: ['CLOSE'] }))
  })

  it('descarta la respuesta de una petición anterior y no la hereda otra incidencia', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const started = vi.fn()
    const aborted = vi.fn()
    server.use(http.get('*/api/v1/incidents/42/available-actions', async ({ request }) => {
      request.signal.addEventListener('abort', aborted); started(); await pending
      return HttpResponse.json({ actions: ['VALIDATE'], canContribute: true })
    }), http.get('*/api/v1/incidents/43/available-actions', () => HttpResponse.json({ actions: ['CLOSE'], canContribute: false })))
    const { result, rerender } = mount()
    await waitFor(() => expect(started).toHaveBeenCalled())

    rerender({ id: 43, revision: 0, enabled: true })
    expect(result.current.actions).toEqual([])
    await waitFor(() => expect(result.current.status).toBe('ready'))
    await act(async () => { release(); await pending })

    expect(aborted).toHaveBeenCalled()
    expect(result.current).toMatchObject({ actions: ['CLOSE'], canContribute: false })
  })
})
