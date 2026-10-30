import type { ReactNode } from 'react'
import { Navigate, Outlet, useLocation } from 'react-router'
import type { Role } from '../lib/labels'
import { useSession } from '../session/context'
import { homeOf } from './access'
import { BottomNav } from './BottomNav'
import './app.css'

/** Rutas con sesión: sin ella, a /login recordando a dónde iba. Con ella, la pantalla y la barra inferior. */
export function RequireSession() {
  const { status, user } = useSession()
  const location = useLocation()
  if (status === 'loading') return <p className="up-loading" role="status">Cargando…</p>
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  return (
    <div className="up-shell">
      <Outlet />
      <BottomNav role={user.role} />
    </div>
  )
}

/** Una ruta que su rol no puede ver lleva a su inicio. */
export function RequireRole({ roles, children }: { roles: readonly Role[]; children: ReactNode }) {
  const { user } = useSession()
  if (!user) return null
  return roles.includes(user.role) ? children : <Navigate to={homeOf(user.role)} replace />
}

/** Entrar y crear cuenta: con sesión, al inicio de su rol. */
export function AnonymousOnly({ children }: { children: ReactNode }) {
  const { status, user } = useSession()
  if (status === 'loading') return <p className="up-loading" role="status">Cargando…</p>
  return user ? <Navigate to={homeOf(user.role)} replace /> : children
}

/** "/" y cualquier ruta que no existe llevan al inicio del rol. */
export function GoHome() {
  const { user } = useSession()
  return user ? <Navigate to={homeOf(user.role)} replace /> : <Navigate to="/login" replace />
}
