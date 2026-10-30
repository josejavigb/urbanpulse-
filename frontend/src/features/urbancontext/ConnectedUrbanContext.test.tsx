import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { ConnectedUrbanContext } from './ConnectedUrbanContext'
import { ConnectedApp } from './ConnectedApp'
import { previewSnapshot } from './preview-fixture'

vi.mock('./ContextMap', () => ({ ContextMap: ({ snapshot }: { snapshot: unknown }) => <div>{snapshot ? 'Mapa de incidencia' : 'Mapa de Málaga'}</div> }))
const endpoint = '*/api/v1/incidents/:id/urban-context'
const selectEndpoint = '*/api/v1/incidents/:id/urban-context\\:select-asset'
const server = setupServer()
beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
afterEach(() => { cleanup(); server.resetHandlers() })
afterAll(() => server.close())
const snapshot = structuredClone(previewSnapshot)

describe('contexto HTTP', () => {
  it('envía el token por cabecera y no asocia al consultar', async () => {
    let authorization: string | null = null
    let posts = 0
    server.use(http.get(endpoint, ({ request }) => { authorization = request.headers.get('Authorization'); return HttpResponse.json(snapshot) }),
      http.post(selectEndpoint, () => { posts++; return HttpResponse.json(snapshot) }))
    render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
    await screen.findByText(`Contexto de la incidencia #${snapshot.incidentId}`)
    expect(authorization).toBe('Bearer test-token')
    expect(posts).toBe(0)
  })
  it('distingue contexto pendiente y permite actualizar', async () => {
    let ready = false
    server.use(http.get(endpoint, () => ready ? HttpResponse.json(snapshot) : HttpResponse.json({ code: 'URBAN_CONTEXT_NOT_FOUND' }, { status: 404 })))
    render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
    await screen.findByText(/El contexto todavía no está disponible/)
    expect(screen.getByText('Mapa de Málaga')).toBeInTheDocument()
    ready = true
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar contexto' }))
    await screen.findByText(`Contexto de la incidencia #${snapshot.incidentId}`)
  })
  it.each([[401, 'UNAUTHENTICATED', 'Inicia sesión'], [401, 'INVALID_TOKEN', 'Inicia sesión'], [403, 'FORBIDDEN', 'No tienes permiso']])
    ('muestra permiso %s por código sin mensaje interno', async (status, code, text) => {
      server.use(http.get(endpoint, () => HttpResponse.json({ code, detail: 'internal-sensitive-detail' }, { status: Number(status) })))
      render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
      await screen.findByRole('heading', { name: new RegExp(String(text)) })
      expect(screen.queryByText(/internal-sensitive/)).not.toBeInTheDocument()
    })
  it('permite reintentar después de fallo de red', async () => {
    server.use(http.get(endpoint, () => HttpResponse.error()))
    render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
    await screen.findByText('No se pudo consultar el contexto urbano')
    server.use(http.get(endpoint, () => HttpResponse.json(snapshot)))
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }))
    await screen.findByText(`Contexto de la incidencia #${snapshot.incidentId}`)
  })
  it('guarda solo la elección explícita y muestra la confirmación del servidor', async () => {
    let submitted: unknown
    server.use(http.get(endpoint, () => HttpResponse.json(snapshot)),
      http.post(selectEndpoint, async ({ request }) => {
        submitted = await request.json()
        return HttpResponse.json({ ...snapshot, selectedAsset: submitted })
      }))
    render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
    const asset = snapshot.nearbyAssets[0]
    await userEvent.click(await screen.findByRole('button', { name: `Asociar ${asset.name}` }))
    await screen.findByRole('button', { name: 'Activo asociado' })
    expect(submitted).toEqual({ externalId: asset.externalId, source: asset.source })
  })
  it('recarga tras conflicto sin reenviar la selección automáticamente', async () => {
    let queries = 0
    let posts = 0
    server.use(http.get(endpoint, () => { queries++; return HttpResponse.json(snapshot) }),
      http.post(selectEndpoint, () => { posts++; return HttpResponse.json({ code: 'URBAN_CONTEXT_CONFLICT' }, { status: 409 }) }))
    render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
    await userEvent.click(await screen.findByRole('button', { name: `Asociar ${snapshot.nearbyAssets[0].name}` }))
    await waitFor(() => expect(queries).toBe(2))
    await screen.findByText(/Otro operador ha cambiado/)
    expect(posts).toBe(1)
  })
  it('no muestra la respuesta anterior al cambiar de incidencia', async () => {
    server.use(http.get(endpoint, ({ params }) => HttpResponse.json({ ...snapshot, incidentId: Number(params.id) })))
    const ui = render(<ConnectedUrbanContext incidentId={42} token="test-token" />)
    await screen.findByText('Contexto de la incidencia #42')
    ui.rerender(<ConnectedUrbanContext incidentId={43} token="test-token" />)
    expect(screen.queryByText('Contexto de la incidencia #42')).not.toBeInTheDocument()
    await screen.findByText('Contexto de la incidencia #43')
  })
  it('abre en Málaga sin datos ficticios y borra la credencial al cambiar consulta', async () => {
    server.use(http.get(endpoint, () => HttpResponse.json(snapshot)))
    render(<ConnectedApp />)
    expect(screen.getByText('Mapa de Málaga')).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Identificador de incidencia'), '42')
    await userEvent.type(screen.getByLabelText('Token de sesión de operador'), 'memory-only-token')
    await userEvent.click(screen.getByRole('button', { name: 'Consultar contexto' }))
    await screen.findByText(`Contexto de la incidencia #${snapshot.incidentId}`)
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
    expect(window.location.href).not.toContain('memory-only-token')
    await userEvent.click(screen.getByRole('button', { name: 'Cambiar consulta y borrar token' }))
    expect(screen.getByLabelText('Token de sesión de operador')).toHaveValue('')
  })
})
