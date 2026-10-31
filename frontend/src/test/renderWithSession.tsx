import { render } from '@testing-library/react'
import type { ReactElement } from 'react'
import type { Role } from '../lib/labels'
import { SessionProvider } from '../session/SessionProvider'
import { saveSession } from '../session/storage'
import { tokenOf, users } from './server'

/**
 * Un componente suelto con la sesión de un rol, sin montar la aplicación entera (como renderApp). La sesión se
 * recupera con GET /users/me: espera con findBy… a lo que el componente pinta cuando ya tiene el usuario.
 */
export function renderWithSession(ui: ReactElement, role: Role) {
  saveSession(tokenOf(users[role]), 3600)
  return render(<SessionProvider>{ui}</SessionProvider>)
}
