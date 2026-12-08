import type { ReactNode } from 'react'
import { Navigate, Outlet, useLocation } from 'react-router'
import { UnreadCountProvider } from '../features/lifecycle/notifications/UnreadCountProvider'
import type { Role } from '../lib/labels'
import { AccessDenied } from './AccessDenied'
import { useSession } from '../session/context'
import { canAccess, homeOf } from './access'
import { TopNav } from './TopNav'
import './app.css'

/**
 * Rutas con sesión: sin ella, a /login recordando a dónde iba (salvo después de "Salir"). Con ella, la pantalla y la
 * cabecera, con el número de avisos sin leer (spec frontend/010).
 */
export function RequireSession() {
  const { status, user, loggedOut } = useSession()
  const location = useLocation()
  if (status === 'loading') return <p className="up-loading" role="status">Cargando…</p>
  const from = `${location.pathname}${location.search}${location.hash}`
  if (!user) return <Navigate to="/login" replace state={loggedOut ? null : { from }} />
  return (
    <UnreadCountProvider>
      <div className="up-shell">
        <a className="up-skip-link" href="#main-content">Saltar al contenido</a>
        <TopNav user={user} />
        <Outlet />
      </div>
    </UnreadCountProvider>
  )
}

/** Una ruta que su rol no puede ver muestra el aviso de acceso denegado, sin cerrar la sesión (spec frontend/019). */
export function RequireRole({ roles, children }: { roles: readonly Role[]; children: ReactNode }) {
  const { user } = useSession()
  if (!user) return null
  return roles.includes(user.role) ? children : <AccessDenied role={user.role} />
}

/**
 * Entrar y crear cuenta. Con sesión (también justo después de entrar), a la ruta que se pedía si su rol puede verla,
 * o al inicio de su rol.
 */
export function AnonymousOnly({ children }: { children: ReactNode }) {
  const { status, user } = useSession()
  const from = (useLocation().state as { from?: string } | null)?.from
  if (status === 'loading') return <p className="up-loading" role="status">Cargando…</p>
  if (!user) return children
  return <Navigate to={from && canAccess(from, user.role) ? from : homeOf(user.role)} replace />
}

/** "/" y cualquier ruta que no existe llevan al inicio del rol. */
export function GoHome() {
  const { user } = useSession()
  return user ? <Navigate to={homeOf(user.role)} replace /> : <Navigate to="/login" replace />
}
