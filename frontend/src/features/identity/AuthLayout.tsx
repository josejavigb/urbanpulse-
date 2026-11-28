import type { ReactNode } from 'react'
import { AppHeader } from '../../ui/AppHeader'
import { ThemeToggle } from '../../ui/ThemeToggle'
import './identity.css'

/** Entrar y crear cuenta: la marca arriba y la tarjeta del formulario (guía visual). */
export function AuthLayout({ children, footer }: { children: ReactNode; footer: ReactNode }) {
  return (
    <>
      <AppHeader>
        <ThemeToggle />
      </AppHeader>
      <main className="up-auth">
        <p className="up-auth__tagline">Gestión de incidencias urbanas de Málaga</p>
        {children}
        <p className="up-auth__switch">{footer}</p>
      </main>
    </>
  )
}
