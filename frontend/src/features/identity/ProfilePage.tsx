import { Page } from '../../app/Page'
import { roleLabels } from '../../lib/labels'
import { useSession } from '../../session/context'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import './identity.css'

/** Perfil (spec frontend/001): quién eres y salir. Al salir, RequireSession lleva a /login. */
export function ProfilePage() {
  const { user, logout } = useSession()
  if (!user) return null

  return (
    <Page title="Perfil">
      <Card className="up-profile">
        <dl>
          <dt>Nombre</dt>
          <dd>{user.fullName}</dd>
          <dt>Correo electrónico</dt>
          <dd>{user.email}</dd>
          <dt>Rol</dt>
          <dd>{roleLabels[user.role]}</dd>
        </dl>
        <Button variant="secondary" block onClick={logout}>Salir</Button>
      </Card>
    </Page>
  )
}
