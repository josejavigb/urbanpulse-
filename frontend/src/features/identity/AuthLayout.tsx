import type { ReactNode } from 'react'
import { PulseIcon } from '../../ui/icons'
import './identity.css'

/** Entrar y crear cuenta: la marca arriba y la tarjeta del formulario (guía visual). */
export function AuthLayout({ children, footer }: { children: ReactNode; footer: ReactNode }) {
  return (
    <main className="up-auth">
      <div className="up-auth__brand">
        <span className="up-auth__logo"><PulseIcon size={36} /></span>
        <p className="up-auth__name">UrbanPulse</p>
        <p className="up-auth__tagline">Gestión de incidencias urbanas de Málaga</p>
      </div>
      {children}
      <p className="up-auth__switch">{footer}</p>
    </main>
  )
}
