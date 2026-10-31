import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { saveSession } from '../../session/storage'
import { server, startApiServer } from '../../test/server'
import { SessionUrbanContext } from './SessionUrbanContext'
import { previewSnapshot } from './preview-fixture'

vi.mock('./ContextMap', () => ({ ContextMap: () => <div>Mapa de Málaga</div> }))
startApiServer()
// El runner aislado de P5 no instala el setup general de frontend/001.
afterEach(() => { cleanup(); sessionStorage.clear() })
beforeEach(() => saveSession('token-2', 3600))
const endpoint = '*/api/v1/incidents/:id/urban-context'
const selectEndpoint = '*/api/v1/incidents/:id/urban-context\\:select-asset'
const snapshot = { ...previewSnapshot, selectedAsset: null }
describe('Contexto en sesión común', () => {
  it('consulta y confirma selección con el token común, sin otra sesión', async () => {
    const post = vi.fn(async ({ request }: { request: Request }) => {
      expect(request.headers.get('Authorization')).toBe('Bearer token-2')
      const selectedAsset = await request.json()
      return HttpResponse.json({ ...snapshot, selectedAsset })
    })
    server.use(http.get(endpoint, () => HttpResponse.json(snapshot)), http.post(selectEndpoint, post))
    render(<SessionUrbanContext incidentId={42} />)
    const buttons = await screen.findAllByRole('button', { name: /^Asociar / })
    await userEvent.click(buttons[0])
    expect(await screen.findByRole('button', { name: 'Activo asociado' })).toBeDisabled()
    expect(post).toHaveBeenCalledTimes(1)
  })
  it('409 vuelve a consultar sin reenviar la asociación', async () => {
    let queries = 0
    const post = vi.fn(() => HttpResponse.json({ code: 'URBAN_CONTEXT_CONFLICT' }, { status: 409 }))
    server.use(http.get(endpoint, () => { queries++; return HttpResponse.json(snapshot) }), http.post(selectEndpoint, post))
    render(<SessionUrbanContext incidentId={42} />)
    await userEvent.click((await screen.findAllByRole('button', { name: /^Asociar / }))[0])
    await waitFor(() => expect(queries).toBe(2))
    expect(post).toHaveBeenCalledTimes(1)
  })
  it('403 y errores desconocidos no muestran mensajes del servidor', async () => {
    server.use(http.get(endpoint, () => HttpResponse.json({ code: 'FORBIDDEN', detail: 'DETALLE INTERNO' }, { status: 403 })))
    render(<SessionUrbanContext incidentId={42} />)
    expect(await screen.findByText('No tienes permiso para consultar este contexto')).toBeInTheDocument()
    expect(screen.queryByText('DETALLE INTERNO')).not.toBeInTheDocument()
  })
  it('cambio de incidencia cancela y descarta un contexto tardío', async () => {
    server.use(http.get(endpoint, async ({ params }) => {
      if (params.id === '42') await delay(150)
      return HttpResponse.json({ ...snapshot, incidentId: Number(params.id) })
    }))
    const view = render(<SessionUrbanContext incidentId={42} />)
    view.rerender(<SessionUrbanContext incidentId={43} />)
    expect(await screen.findByRole('heading', { name: 'Contexto de la incidencia #43' })).toBeInTheDocument()
    await delay(170)
    expect(screen.queryByText('Contexto de la incidencia #42')).not.toBeInTheDocument()
  })
})
