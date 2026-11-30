import type { ReactNode } from 'react'
import { BrandLogo } from './BrandLogo'
import './ui.css'

export function AppHeader({ children }: { children: ReactNode }) {
  return (
    <header className="up-topbar">
      <BrandLogo />
      {children}
    </header>
  )
}
