import type { ComponentType } from 'react'
import { NavLink } from 'react-router'
import type { Role } from '../lib/labels'
import { BellIcon, ListIcon, MapIcon, PlusIcon, UserIcon } from '../ui/icons'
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

export function BottomNav({ role }: { role: Role }) {
  const items = role === 'CITIZEN' ? citizenItems : staffItems
  return (
    <nav className={`up-nav${role === 'CITIZEN' ? '' : ' up-nav--staff'}`} aria-label="Navegación principal">
      {items.map(({ to, label, Icon }) => isNavigationAvailable(to) ? (
        // end: /incidents no se marca cuando estás en /incidents/new
        <NavLink key={to} to={to} end className="up-nav__item">
          <Icon />
          <span>{label}</span>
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
