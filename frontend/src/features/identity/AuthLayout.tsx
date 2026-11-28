import type { ReactNode } from 'react'
import { BrandLogo } from '../../ui/BrandLogo'
import { ThemeToggle } from '../../ui/ThemeToggle'
import './identity.css'

/** Entrar y crear cuenta: la marca arriba y la tarjeta del formulario (guía visual). */
export function AuthLayout({ children, footer }: { children: ReactNode; footer: ReactNode }) {
  return (
    <>
      <header className="up-topbar">
        <BrandLogo />
        <ThemeToggle />
      </header>
      <main className="up-auth">
        <p className="up-auth__tagline">Gestión de incidencias urbanas de Málaga</p>
        {children}
        <p className="up-auth__switch">{footer}</p>
      </main>
    </>
  )
}
