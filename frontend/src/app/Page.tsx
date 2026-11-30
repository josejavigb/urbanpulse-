import type { ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { BackIcon } from '../ui/icons'
import './app.css'

type Props = { title: string; back?: boolean; children: ReactNode }

/** Contenido de una pantalla con sesión, debajo de la navegación de RequireSession. */
export function Page({ title, back = false, children }: Props) {
  const navigate = useNavigate()
  return (
    <main id="main-content" className="up-page" tabIndex={-1}>
      <div className="up-page__heading">
        {back && <button type="button" className="up-icon-button" onClick={() => navigate(-1)} aria-label="Volver"><BackIcon /></button>}
        <h1>{title}</h1>
      </div>
      {children}
    </main>
  )
}
