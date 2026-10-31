import { useCallback, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { ApiError, apiFetch, onUnauthorized } from '../api/client'
import type { components } from '../api/generated/api'
import { messageFor } from '../lib/errors'
import type { UserMessage } from '../lib/errors'
import { SessionContext } from './context'
import type { Session, User } from './context'
import { clearSession, hasExpiredSession, loadSession, saveSession } from './storage'

type TokenResponse = components['schemas']['TokenResponse']
type State = Pick<Session, 'status' | 'user' | 'notice' | 'loggedOut'>

const EXPIRED = messageFor('UNAUTHENTICATED')

function fetchMe(): Promise<User> {
  return apiFetch<User>('/api/v1/users/me')
}

/** Sesión del cliente web (spec frontend/001): entrar, crear cuenta, salir y caducidad del token. */
export function SessionProvider({ children }: { children: ReactNode }) {
  // Una sesión guardada que caducó con la app cerrada avisa igual que si caduca con la app abierta
  const [state, setState] = useState<State>(() => ({
    status: loadSession() ? 'loading' : 'anonymous', user: null, notice: hasExpiredSession() ? EXPIRED : null, loggedOut: false,
  }))

  // Y se borra, fuera del inicializador para que no tenga efectos
  useEffect(() => {
    if (hasExpiredSession()) clearSession()
  }, [])

  const expire = useCallback((notice: UserMessage = EXPIRED) => {
    clearSession()
    setState({ status: 'anonymous', user: null, notice, loggedOut: false })
  }, [])

  // Al arrancar, recupera la sesión guardada si no ha caducado
  useEffect(() => {
    if (!loadSession()) return
    let active = true
    fetchMe()
      .then(user => { if (active) setState({ status: 'authenticated', user, notice: null, loggedOut: false }) })
      .catch((error: unknown) => {
        if (!active) return
        expire(error instanceof ApiError && error.status !== 401 ? messageFor(error.code) : EXPIRED)
      })
    return () => { active = false }
  }, [expire])

  // Un 401 con sesión, en cualquier petición, la da por caducada
  useEffect(() => onUnauthorized(() => expire()), [expire])

  // Y también cuando llega su hora, aunque no se haga ninguna petición
  const expiresAt = state.status === 'authenticated' ? loadSession()?.expiresAt : undefined
  useEffect(() => {
    if (expiresAt === undefined) return
    const timer = window.setTimeout(() => expire(), Math.max(0, expiresAt - Date.now()))
    return () => window.clearTimeout(timer)
  }, [expiresAt, expire])

  const login = useCallback(async (email: string, password: string) => {
    const token = await apiFetch<TokenResponse>('/api/v1/auth/login', { method: 'POST', body: { email, password } })
    // En el contrato los campos son opcionales: sin ellos no se guarda una sesión vacía o ya caducada
    if (!token.accessToken || !token.expiresInSeconds) throw new ApiError(200, 'REQUEST_FAILED')
    saveSession(token.accessToken, token.expiresInSeconds)
    try {
      const user = await fetchMe()
      setState({ status: 'authenticated', user, notice: null, loggedOut: false })
      return user
    } catch (error) {
      clearSession()
      throw error
    }
  }, [])

  const register = useCallback(async (fullName: string, email: string, password: string) => {
    await apiFetch('/api/v1/auth/register', { method: 'POST', body: { fullName, email, password } })
    return login(email, password)
  }, [login])

  const logout = useCallback(() => {
    clearSession()
    setState({ status: 'anonymous', user: null, notice: null, loggedOut: true })
  }, [])

  const value = useMemo<Session>(() => ({ ...state, login, register, logout }), [state, login, register, logout])
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>
}
