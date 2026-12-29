import { matchPath } from 'react-router'
import type { Role } from '../lib/labels'

export const ALL_ROLES: Role[] = ['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR']
export const STAFF: Role[] = ['OPERATOR', 'TECHNICIAN', 'ADMIN']
// Quien comunica y trabaja incidencias; el auditor solo lee la auditoría (spec frontend/019, criterio 12)
export const INCIDENT_ROLES: Role[] = ['CITIZEN', ...STAFF]

/**
 * Las rutas con sesión de la v1, con sus roles y su dueño (spec frontend/001, "Rutas"). Una ruta nueva se añade aquí,
 * en routes.tsx y en la tabla de la spec; `available: false` la deja en la navegación como "en preparación".
 */
export const protectedRoutes = [
  { path: '/incidents', screen: 'Mis incidencias', roles: ['CITIZEN'], owner: 'P2' },
  { path: '/incidents/new', screen: 'Nueva incidencia', roles: ['CITIZEN'], owner: 'P2' },
  { path: '/incidents/:id', screen: 'Detalle de la incidencia', roles: INCIDENT_ROLES, owner: 'P5, y P3 el panel de acciones' },
  { path: '/inbox', screen: 'Bandeja', roles: STAFF, owner: 'P4' },
  // El técnico vuelve al mapa cuando search lo limite a sus departamentos (deuda D-S2, spec frontend/018)
  { path: '/map', screen: 'Mapa', roles: ['OPERATOR', 'ADMIN'], owner: 'P4' },
  { path: '/notifications', screen: 'Avisos', roles: ALL_ROLES, owner: 'P3' },
  { path: '/profile', screen: 'Perfil', roles: ALL_ROLES, owner: 'P1' },
  { path: '/audit-logs', screen: 'Auditoría', roles: ['AUDITOR', 'ADMIN'], owner: 'P1' },
  { path: '/audit-panel', screen: 'Panel de auditoría', roles: ['AUDITOR', 'ADMIN'], owner: 'P3' },
  { path: '/admin', screen: 'Administración', roles: ['ADMIN'], owner: 'P1' },
  { path: '/admin/departments', screen: 'Departamentos', roles: ['ADMIN'], owner: 'P1' },
  { path: '/admin/categories', screen: 'Categorías', roles: ['ADMIN'], owner: 'P1' },
  { path: '/admin/audit-logs', screen: 'Auditoría', roles: ['ADMIN'], owner: 'P1' },
  { path: '/admin/technicians', screen: 'Técnicos', roles: ['ADMIN'], owner: 'P1' },
  { path: '/admin/teams', screen: 'Equipos', roles: ['ADMIN'], owner: 'P1' },
  { path: '/admin/priority-suggestions', screen: 'Prioridad sugerida', roles: ['ADMIN'], owner: 'P3' },
  { path: '/admin/auto-close-deadlines', screen: 'Plazo de cierre', roles: ['ADMIN'], owner: 'P3' },
  { path: '/admin/staff', screen: 'Cuentas de personal', roles: ['ADMIN'], owner: 'P1' },
] as const satisfies readonly { path: string; screen: string; roles: readonly Role[]; owner: string; available?: boolean }[]

/** Disponibilidad en la navegación; no cambia los permisos ni el acceso directo a una ruta. */
export function isNavigationAvailable(path: string): boolean {
  const route = protectedRoutes.find(candidate => candidate.path === path)
  return route !== undefined && (route as { available?: boolean }).available !== false
}

/**
 * El inicio de cada rol: el ciudadano, sus incidencias; el administrador, la administración (spec frontend/008); el
 * auditor, la auditoría (spec frontend/019); el resto del personal, la bandeja. Un rol nuevo sin inicio no compila.
 */
const homes: Record<Role, string> = {
  CITIZEN: '/incidents',
  OPERATOR: '/inbox',
  TECHNICIAN: '/inbox',
  ADMIN: '/admin',
  AUDITOR: '/audit-logs',
}

export function homeOf(role: Role): string {
  return homes[role]
}

/** Si un rol puede abrir una ruta con sesión (con o sin query y hash). Las rutas que no existen no se pueden abrir. */
export function canAccess(path: string, role: Role): boolean {
  const pathname = path.split(/[?#]/)[0]
  // Las rutas fijas antes que las de parámetro: /incidents/new no es el detalle de "new"
  const route = protectedRoutes.find(candidate => !candidate.path.includes(':') && matchPath(candidate.path, pathname))
    ?? protectedRoutes.find(candidate => matchPath(candidate.path, pathname))
  return route !== undefined && (route.roles as readonly Role[]).includes(role)
}
