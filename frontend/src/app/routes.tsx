import type { RouteObject } from 'react-router'
import { AdminHomePage } from '../features/identity/admin/AdminHomePage'
import { AuditLogPage } from '../features/identity/admin/AuditLogPage'
import { CategoriesPage } from '../features/identity/admin/CategoriesPage'
import { DepartmentsPage } from '../features/identity/admin/DepartmentsPage'
import { StaffPage } from '../features/identity/admin/StaffPage'
import { TechniciansPage } from '../features/identity/admin/TechniciansPage'
import { LoginPage } from '../features/identity/LoginPage'
import { ProfilePage } from '../features/identity/ProfilePage'
import { RegisterPage } from '../features/identity/RegisterPage'
import { IncidentDetailPage } from '../features/incidents/detail/IncidentDetailPage'
import { MyIncidentsPage } from '../features/incidents/list/MyIncidentsPage'
import { NewIncidentPage } from '../features/incidents/new/NewIncidentPage'
import { PrioritySuggestionsPage } from '../features/lifecycle/admin/PrioritySuggestionsPage'
import { NotificationsPage } from '../features/lifecycle/notifications/NotificationsPage'
import { InboxPage } from '../features/search/inbox/InboxPage'
import { UnderConstruction } from '../ui/UnderConstruction'
import { protectedRoutes } from './access'
import { AnonymousOnly, GoHome, RequireRole, RequireSession } from './guards'
import { Page } from './Page'
import { ToAuditLogs } from './ToAuditLogs'

// Hueco de una pantalla que aún no existe. Su dueño lo sustituye por la suya en screens (spec frontend/001)
function placeholder(screen: string) {
  return <Page title={screen}><UnderConstruction screen={screen} /></Page>
}

/** La pantalla de cada ruta con sesión (protectedRoutes, en access.ts). */
const screens: Record<(typeof protectedRoutes)[number]['path'], React.ReactNode> = {
  '/incidents': <MyIncidentsPage />, // P2
  '/incidents/new': <NewIncidentPage />, // P2
  '/incidents/:id': <IncidentDetailPage />, // P5, y P3 el panel de acciones
  '/inbox': <InboxPage />, // P4
  '/map': placeholder('Mapa'), // P4
  '/notifications': <NotificationsPage />, // P3
  '/profile': <ProfilePage />, // P1
  '/audit-logs': <AuditLogPage />, // P1
  '/admin': <AdminHomePage />, // P1
  '/admin/departments': <DepartmentsPage />, // P1
  '/admin/categories': <CategoriesPage />, // P1
  '/admin/audit-logs': <ToAuditLogs />, // P1
  '/admin/technicians': <TechniciansPage />, // P1
  '/admin/priority-suggestions': <PrioritySuggestionsPage />, // P3
  '/admin/staff': <StaffPage />, // P1
}

export const routes: RouteObject[] = [
  { path: '/login', element: <AnonymousOnly><LoginPage /></AnonymousOnly> },
  { path: '/register', element: <AnonymousOnly><RegisterPage /></AnonymousOnly> },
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
