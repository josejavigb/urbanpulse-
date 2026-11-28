import { act, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, useNavigate } from 'react-router'
import { describe, expect, it } from 'vitest'
import { useSession } from '../../../session/context'
import { renderWithSession } from '../../../test/renderWithSession'
import { PASSWORD, server, startApiServer, users } from '../../../test/server'
import { useUnreadCount } from './unreadCount'
import { UnreadCountProvider } from './UnreadCountProvider'

startApiServer()

// Muestra lo que da el proveedor y deja actualizar, navegar y cambiar de cuenta
function Probe() {
  const { count, refresh } = useUnreadCount()
  const { user, login, logout } = useSession()
  const navigate = useNavigate()
  return (
    <>
      <p data-testid="count">{count === null ? 'sin número' : String(count)}</p>
      <p>{user ? user.email : 'sin sesión'}</p>
      <button type="button" onClick={refresh}>Actualizar</button>
      <button type="button" onClick={() => { void navigate('/otra') }}>Navegar</button>
      <button type="button" onClick={logout}>Salir</button>
      <button type="button" onClick={() => { login(users.OPERATOR.email, PASSWORD).catch(() => undefined) }}>Entrar como operador</button>
    </>
  )
}

function renderProvider() {
  renderWithSession(<MemoryRouter><UnreadCountProvider><Probe /></UnreadCountProvider></MemoryRouter>, 'CITIZEN')
}

const shown = () => screen.getByTestId('count')

// Cada petición a unread-count recibe la respuesta siguiente; devuelve cuántas se han atendido
function unreadCountResponds(...responses: (() => Response | Promise<Response>)[]): { served: number } {
  const calls = { served: 0 }
  server.use(http.get('*/api/v1/notifications/unread-count', async () => {
    const respond = responses[Math.min(calls.served, responses.length - 1)]
    calls.served += 1
    return respond()
  }))
  return calls
}

const count = (unreadCount: number) => () => HttpResponse.json({ unreadCount })
const failure = () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })

// Una respuesta que no llega hasta que el test la suelta; delivered dice si ya se ha enviado
function held(unreadCount: number) {
  let release: () => void = () => undefined
  const gate = new Promise<void>(resolve => { release = resolve })
  const state = { delivered: false }
  return {
    release, state,
    respond: async () => { await gate; state.delivered = true; return HttpResponse.json({ unreadCount }) },
  }
}

// Deja que terminen las respuestas pendientes antes de comprobar que algo no ha cambiado
const settle = () => act(() => new Promise(resolve => setTimeout(resolve, 50)))

describe('UnreadCountProvider (spec frontend/010)', () => {
  it('al montarse pide el número y lo da', async () => {
    unreadCountResponds(count(3))
    renderProvider()

    await waitFor(() => expect(shown()).toHaveTextContent('3'))
  })

  it('el número es el total de la API, no el de la página de avisos cargada (criterio 5)', async () => {
    let listRequested = false
    server.use(http.get('*/api/v1/notifications', () => {
      listRequested = true
      return HttpResponse.json({ items: [{ id: 1, incidentId: 42, message: 'Aviso', read: false, createdAt: '2026-11-27T10:00:00Z' }], nextPageToken: 'cursor-2' })
    }))
    unreadCountResponds(count(57))
    renderProvider()

    await waitFor(() => expect(shown()).toHaveTextContent('57'))
    expect(listRequested).toBe(false)
  })

  it('refresh() y el cambio de ruta lo vuelven a pedir', async () => {
    const calls = unreadCountResponds(count(3), count(2), count(5))
    renderProvider()
    const user = userEvent.setup()
    await waitFor(() => expect(shown()).toHaveTextContent('3'))

    await user.click(screen.getByRole('button', { name: 'Actualizar' }))
    await waitFor(() => expect(shown()).toHaveTextContent('2'))

    await user.click(screen.getByRole('button', { name: 'Navegar' }))
    await waitFor(() => expect(shown()).toHaveTextContent('5'))
    expect(calls.served).toBe(3)
  })

  it('si falla, conserva el último número sin mostrar ningún error (criterio 6)', async () => {
    const calls = unreadCountResponds(count(3), failure)
    renderProvider()
    await waitFor(() => expect(shown()).toHaveTextContent('3'))

    await userEvent.setup().click(screen.getByRole('button', { name: 'Navegar' }))
    await waitFor(() => expect(calls.served).toBe(2))
    await settle()

    expect(shown()).toHaveTextContent('3')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('si falla la primera vez, no hay número (criterio 6)', async () => {
    const calls = unreadCountResponds(failure)
    renderProvider()

    await waitFor(() => expect(calls.served).toBe(1))
    await settle()

    expect(shown()).toHaveTextContent('sin número')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('si la respuesta de una petición anterior llega después de la de la última, se descarta', async () => {
    const first = held(9)
    unreadCountResponds(first.respond, count(4))
    renderProvider()
    await screen.findByText(users.CITIZEN.email)

    await userEvent.setup().click(screen.getByRole('button', { name: 'Actualizar' }))
    await waitFor(() => expect(shown()).toHaveTextContent('4'))
    first.release()
    await waitFor(() => expect(first.state.delivered).toBe(true))
    await settle()

    expect(shown()).toHaveTextContent('4')
  })

  it('con otra cuenta no queda el número de la anterior (criterio 7)', async () => {
    const operator = held(7)
    server.use(http.get('*/api/v1/notifications/unread-count', ({ request }) =>
      request.headers.get('Authorization') === 'Bearer token-1' ? HttpResponse.json({ unreadCount: 3 }) : operator.respond()))
    renderProvider()
    const user = userEvent.setup()
    await waitFor(() => expect(shown()).toHaveTextContent('3'))

    await user.click(screen.getByRole('button', { name: 'Salir' }))
    await user.click(screen.getByRole('button', { name: 'Entrar como operador' }))
    await screen.findByText(users.OPERATOR.email)

    expect(shown()).toHaveTextContent('sin número')
    operator.release()
    await waitFor(() => expect(shown()).toHaveTextContent('7'))
  })
})
