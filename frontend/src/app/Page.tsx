import type { ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { roleLabels } from '../lib/labels'
import { useSession } from '../session/context'
import { AppHeader } from '../ui/AppHeader'
import './app.css'

type Props = { title: string; back?: boolean; children: ReactNode }

/** Una pantalla con sesión: cabecera (con el rol si es personal) y contenido. La barra inferior la pone RequireSession. */
export function Page({ title, back = false, children }: Props) {
  const navigate = useNavigate()
  const { user } = useSession()
  const roleLabel = user && user.role !== 'CITIZEN' ? roleLabels[user.role] : undefined
  return (
    <>
      <AppHeader title={title} onBack={back ? () => navigate(-1) : undefined} roleLabel={roleLabel} />
      <main className="up-page">{children}</main>
    </>
  )
}
