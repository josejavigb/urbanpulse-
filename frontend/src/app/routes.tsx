import type { RouteObject } from 'react-router'
import { UnderConstruction } from '../ui/UnderConstruction'
import { protectedRoutes } from './access'
import { AnonymousOnly, GoHome, RequireRole, RequireSession } from './guards'
import { Page } from './Page'

// Hueco de una pantalla que aún no existe. Su dueño lo sustituye por la suya en screens (spec frontend/001)
function placeholder(screen: string) {
  return <Page title={screen}><UnderConstruction screen={screen} /></Page>
}

/** La pantalla de cada ruta con sesión (protectedRoutes, en access.ts). */
const screens: Record<(typeof protectedRoutes)[number]['path'], React.ReactNode> = {
  '/incidents': placeholder('Mis incidencias'), // P2
  '/incidents/new': placeholder('Nueva incidencia'), // P2
  '/incidents/:id': placeholder('Detalle de la incidencia'), // P5, y P3 el panel de acciones
  '/inbox': placeholder('Bandeja'), // P4
  '/map': placeholder('Mapa'), // P4
  '/notifications': placeholder('Avisos'), // P3
  '/profile': placeholder('Perfil'), // P1
}

export const routes: RouteObject[] = [
  { path: '/login', element: <AnonymousOnly>{placeholder('Entrar')}</AnonymousOnly> },
  { path: '/register', element: <AnonymousOnly>{placeholder('Crear cuenta')}</AnonymousOnly> },
  {
    element: <RequireSession />,
    children: [
      ...protectedRoutes.map(route => ({
        path: route.path,
        element: <RequireRole roles={route.roles}>{screens[route.path]}</RequireRole>,
      })),
      { path: '/', element: <GoHome /> },
    ],
  },
  { path: '*', element: <GoHome /> },
]
