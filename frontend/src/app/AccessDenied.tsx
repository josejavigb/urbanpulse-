import { useNavigate } from 'react-router'
import type { Role } from '../lib/labels'
import { Alert } from '../ui/Alert'
import { Button } from '../ui/Button'
import { homeOf } from './access'
import { Page } from './Page'

/**
 * Una ruta que existe pero que el rol no puede ver (spec frontend/019, criterios 8 y 9; vistas aprobadas de #201). La
 * sesión sigue abierta y la URL no cambia. El texto no dice nada de la pantalla pedida.
 */
export function AccessDenied({ role }: { role: Role }) {
  const navigate = useNavigate()
  return (
    <Page title="Acceso denegado" focusTitle>
      <Alert tone="info" message={{
        title: 'No tienes permiso para ver esta página con tu cuenta.',
        detail: 'Tu sesión sigue abierta. Puedes volver a tu área.',
      }} />
      <div>
        <Button onClick={() => navigate(homeOf(role))}>Ir a mi área</Button>
      </div>
    </Page>
  )
}
