import { useEffect, useRef } from 'react'
import type { ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { BackIcon } from '../ui/icons'
import './app.css'

type Props = { title: string; back?: boolean; focusTitle?: boolean; children: ReactNode }

/**
 * Contenido de una pantalla con sesión, debajo de la navegación de RequireSession. Con focusTitle, el foco va al título
 * al montarse (un aviso que sustituye a la pantalla pedida, como el de acceso denegado).
 */
export function Page({ title, back = false, focusTitle = false, children }: Props) {
  const navigate = useNavigate()
  const heading = useRef<HTMLHeadingElement>(null)
  useEffect(() => {
    if (focusTitle) heading.current?.focus()
  }, [focusTitle])
  return (
    <main id="main-content" className="up-page" tabIndex={-1}>
      <div className="up-page__heading">
        {back && <button type="button" className="up-icon-button" onClick={() => navigate(-1)} aria-label="Volver"><BackIcon /></button>}
        <h1 ref={heading} tabIndex={focusTitle ? -1 : undefined}>{title}</h1>
      </div>
      {children}
    </main>
  )
}
