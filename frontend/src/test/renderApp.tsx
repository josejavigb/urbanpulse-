import { render } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { routes } from '../app/routes'
import type { Role } from '../lib/labels'
import { SessionProvider } from '../session/SessionProvider'
import { saveSession } from '../session/storage'
import { ThemeProvider } from '../ui/ThemeProvider'
import { tokenOf, users } from './server'

/** La aplicación entera en una ruta, con la sesión de un rol si se indica. Devuelve el router para mirar la ruta. */
export function renderApp(path: string, role?: Role) {
  if (role) saveSession(tokenOf(users[role]), 3600)
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<ThemeProvider><SessionProvider><RouterProvider router={router} /></SessionProvider></ThemeProvider>)
  return router
}
