import type { RouteObject } from 'react-router'
import { AdminHomePage } from '../features/identity/admin/AdminHomePage'
import { AuditLogPage } from '../features/identity/admin/AuditLogPage'
import { CategoriesPage } from '../features/identity/admin/CategoriesPage'
import { DepartmentsPage } from '../features/identity/admin/DepartmentsPage'
import { StaffPage } from '../features/identity/admin/StaffPage'
import { TeamsPage } from '../features/identity/admin/TeamsPage'
import { TechniciansPage } from '../features/identity/admin/TechniciansPage'
import { LoginPage } from '../features/identity/LoginPage'
import { ProfilePage } from '../features/identity/ProfilePage'
import { RegisterPage } from '../features/identity/RegisterPage'
import { IncidentDetailPage } from '../features/incidents/detail/IncidentDetailPage'
import { MyIncidentsPage } from '../features/incidents/list/MyIncidentsPage'
import { NewIncidentPage } from '../features/incidents/new/NewIncidentPage'
import { AutoCloseDeadlinesPage } from '../features/lifecycle/admin/AutoCloseDeadlinesPage'
import { AuditPanelPage } from '../features/lifecycle/audit/AuditPanelPage'
import { PrioritySuggestionsPage } from '../features/lifecycle/admin/PrioritySuggestionsPage'
import { NotificationsPage } from '../features/lifecycle/notifications/NotificationsPage'
import { InboxPage } from '../features/search/inbox/InboxPage'
import { MapPage } from '../features/search/map/MapPage'
import { PanelPage } from '../features/search/panel/PanelPage'
import { protectedRoutes } from './access'
import { AnonymousOnly, GoHome, RequireRole, RequireSession } from './guards'
import { ToAuditLogs } from './ToAuditLogs'

/** La pantalla de cada ruta con sesión (protectedRoutes, en access.ts). */
const screens: Record<(typeof protectedRoutes)[number]['path'], React.ReactNode> = {
  '/incidents': <MyIncidentsPage />, // P2
  '/incidents/new': <NewIncidentPage />, // P2
  '/incidents/:id': <IncidentDetailPage />, // P5, y P3 el panel de acciones
  '/inbox': <InboxPage />, // P4
  '/panel': <PanelPage />, // P4
  '/map': <MapPage />, // P4
  '/notifications': <NotificationsPage />, // P3
  '/profile': <ProfilePage />, // P1
  '/audit-logs': <AuditLogPage />, // P1
  '/audit-panel': <AuditPanelPage />, // P3
  '/admin': <AdminHomePage />, // P1
  '/admin/departments': <DepartmentsPage />, // P1
  '/admin/categories': <CategoriesPage />, // P1
  '/admin/audit-logs': <ToAuditLogs />, // P1
  '/admin/technicians': <TechniciansPage />, // P1
  '/admin/teams': <TeamsPage />, // P1
  '/admin/priority-suggestions': <PrioritySuggestionsPage />, // P3
  '/admin/auto-close-deadlines': <AutoCloseDeadlinesPage />, // P3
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
