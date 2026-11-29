import type { ComponentType } from 'react'
import { NavLink } from 'react-router'
import { useUnreadCount } from '../features/lifecycle/notifications/unreadCount'
import type { Role } from '../lib/labels'
import { BellIcon, ListIcon, MapIcon, PlusIcon, SettingsIcon, UserIcon } from '../ui/icons'
import { isNavigationAvailable } from './access'
import './app.css'

type Item = { to: string; label: string; Icon: ComponentType }

const citizenItems: Item[] = [
  { to: '/incidents', label: 'Mis incidencias', Icon: ListIcon },
  { to: '/incidents/new', label: 'Nueva', Icon: PlusIcon },
  { to: '/notifications', label: 'Avisos', Icon: BellIcon },
  { to: '/profile', label: 'Perfil', Icon: UserIcon },
]

const staffItems: Item[] = [
  { to: '/inbox', label: 'Bandeja', Icon: ListIcon },
  { to: '/incidents/new', label: 'Nueva', Icon: PlusIcon },
  { to: '/map', label: 'Mapa', Icon: MapIcon },
  { to: '/notifications', label: 'Avisos', Icon: BellIcon },
  { to: '/profile', label: 'Perfil', Icon: UserIcon },
]

// El administrador no comunica incidencias: en lugar de "Nueva", su administración (spec frontend/008)
const adminItems: Item[] = [
  { to: '/admin', label: 'Administración', Icon: SettingsIcon },
  { to: '/inbox', label: 'Bandeja', Icon: ListIcon },
  { to: '/map', label: 'Mapa', Icon: MapIcon },
  { to: '/notifications', label: 'Avisos', Icon: BellIcon },
  { to: '/profile', label: 'Perfil', Icon: UserIcon },
]

const itemsOf: Record<Role, Item[]> = { CITIZEN: citizenItems, OPERATOR: staffItems, TECHNICIAN: staffItems, ADMIN: adminItems }

// A partir de 100 se ve "99+"; el nombre accesible dice el número real (spec frontend/010, decisión 4)
const shortCount = (count: number) => (count > 99 ? '99+' : String(count))

export function BottomNav({ role }: { role: Role }) {
  const items = itemsOf[role]
  const { count } = useUnreadCount()
  // Solo "Avisos" lleva número, y solo si hay alguno sin leer
  const unreadOf = (to: string) => (to === '/notifications' && count ? count : 0)
  return (
    <nav className={`up-nav${role === 'CITIZEN' ? '' : ' up-nav--staff'}`} aria-label="Navegación principal">
      {items.map(({ to, label, Icon }) => isNavigationAvailable(to) ? (
        // end: /incidents no se marca cuando estás en /incidents/new
        <NavLink key={to} to={to} end className="up-nav__item" aria-label={unreadOf(to) ? `${label}, ${unreadOf(to)} sin leer` : undefined}>
          <Icon />
          <span>{label}</span>
          {unreadOf(to) ? <span className="up-nav__count" aria-hidden="true">{shortCount(unreadOf(to))}</span> : null}
        </NavLink>
      ) : (
        <button key={to} type="button" className="up-nav__item up-nav__item--pending" disabled aria-label={`${label}: en preparación`}>
          <Icon />
          <span>{label}<small>En preparación</small></span>
        </button>
      ))}
    </nav>
  )
}
