import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { apiFetch } from '../api/client'
import { PASSWORD, server, startApiServer, tokenOf, users } from '../test/server'
import { useSession } from './context'
import { SessionProvider } from './SessionProvider'
import { loadSession, saveSession } from './storage'

startApiServer()

// Pantalla mínima para mirar la sesión desde fuera
function Probe() {
  const session = useSession()
  const [error, setError] = useState('')
  return (
    <div>
      <p>estado: {session.status}</p>
      <p>usuario: {session.user?.email ?? '-'}</p>
      <p>aviso: {session.notice ? `${session.notice.title} ${session.notice.detail ?? ''}`.trim() : '-'}</p>
      <p>error: {error || '-'}</p>
      <button onClick={() => session.login('ciudadano@urbanpulse.dev', PASSWORD).catch(e => setError(e.code))}>bien</button>
      <button onClick={() => session.login('ciudadano@urbanpulse.dev', 'mala').catch(e => setError(e.code))}>mal</button>
      <button onClick={() => apiFetch('/api/v1/users/me').catch(e => setError(e.code))}>pedir</button>
    </div>
  )
}

const renderProbe = () => render(<SessionProvider><Probe /></SessionProvider>)

describe('SessionProvider', () => {
  it('al entrar, guarda el token en sessionStorage y pide el usuario', async () => {
    renderProbe()
    await userEvent.click(screen.getByRole('button', { name: 'bien' }))

    expect(await screen.findByText('estado: authenticated')).toBeInTheDocument()
    expect(screen.getByText('usuario: ciudadano@urbanpulse.dev')).toBeInTheDocument()
    expect(loadSession()?.token).toBe(tokenOf(users.CITIZEN))
  })

  it('si la respuesta de entrar no trae token o caducidad, falla sin guardar una sesión vacía', async () => {
    server.use(http.post('*/api/v1/auth/login', () => HttpResponse.json({ tokenType: 'Bearer' })))
    renderProbe()
    await userEvent.click(screen.getByRole('button', { name: 'bien' }))

    expect(await screen.findByText('error: REQUEST_FAILED')).toBeInTheDocument()
    expect(sessionStorage.length).toBe(0)
  })

  it('con credenciales incorrectas, no guarda ningún token', async () => {
    renderProbe()
    await userEvent.click(screen.getByRole('button', { name: 'mal' }))

    expect(await screen.findByText('error: INVALID_CREDENTIALS')).toBeInTheDocument()
    expect(screen.getByText('estado: anonymous')).toBeInTheDocument()
    expect(loadSession()).toBeNull()
  })

  it('al recargar con una sesión guardada y no caducada, sigue dentro', async () => {
    saveSession(tokenOf(users.OPERATOR), 3600)
    renderProbe()

    expect(screen.getByText('estado: loading')).toBeInTheDocument()
    expect(await screen.findByText('usuario: operador@urbanpulse.dev')).toBeInTheDocument()
  })

  it('al recargar con una sesión guardada pero caducada, la borra y avisa de que ha caducado', () => {
    saveSession(tokenOf(users.OPERATOR), 3600, Date.now() - 2 * 3600 * 1000)
    renderProbe()

    expect(screen.getByText('estado: anonymous')).toBeInTheDocument()
    expect(screen.getByText('aviso: Tu sesión ha caducado. Vuelve a entrar.')).toBeInTheDocument()
    expect(sessionStorage.length).toBe(0)
  })

  it('si una petición responde 401, borra la sesión y avisa de que ha caducado', async () => {
    saveSession(tokenOf(users.CITIZEN), 3600)
    renderProbe()
    await screen.findByText('estado: authenticated')
    server.use(http.get('*/api/v1/users/me', () => HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))

    await userEvent.click(screen.getByRole('button', { name: 'pedir' }))

    expect(await screen.findByText('aviso: Tu sesión ha caducado. Vuelve a entrar.')).toBeInTheDocument()
    expect(screen.getByText('estado: anonymous')).toBeInTheDocument()
    expect(loadSession()).toBeNull()
  })

  it('cuando llega la hora de caducar, cierra la sesión sin esperar a otra petición', async () => {
    // El reloj falso avanza solo para que MSW y las promesas sigan funcionando
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      renderProbe()
      await userEvent.click(screen.getByRole('button', { name: 'bien' }))
      await screen.findByText('estado: authenticated')

      await act(async () => { vi.advanceTimersByTime(3600 * 1000 + 1) })

      await waitFor(() => expect(screen.getByText('aviso: Tu sesión ha caducado. Vuelve a entrar.')).toBeInTheDocument())
      expect(loadSession()).toBeNull()
    } finally {
      vi.useRealTimers()
    }
  })
})
