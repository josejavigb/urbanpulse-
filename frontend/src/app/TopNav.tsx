import { useId, useRef, useState } from 'react'
import type { ComponentType, KeyboardEvent } from 'react'
import { NavLink, useLocation } from 'react-router'
import { useUnreadCount } from '../features/lifecycle/notifications/unreadCount'
import { roleLabels, type Role } from '../lib/labels'
import type { User } from '../session/context'
import { AppHeader } from '../ui/AppHeader'
import { BellIcon, ListIcon, MapIcon, MenuIcon, PlusIcon, SettingsIcon } from '../ui/icons'
import { ThemeToggle } from '../ui/ThemeToggle'
import { isNavigationAvailable } from './access'
import './app.css'

type Item = { to: string; label: string; Icon: ComponentType<{ size?: number }> }

const citizenItems: Item[] = [
  { to: '/incidents', label: 'Mis incidencias', Icon: ListIcon },
  { to: '/incidents/new', label: 'Nueva', Icon: PlusIcon },
]

const operatorItems: Item[] = [
  { to: '/inbox', label: 'Bandeja', Icon: ListIcon },
  { to: '/incidents/new', label: 'Nueva', Icon: PlusIcon },
  { to: '/map', label: 'Mapa', Icon: MapIcon },
]

// Sin mapa hasta que search lo limite a sus departamentos (deuda D-S2, spec frontend/018)
const technicianItems: Item[] = [
  { to: '/inbox', label: 'Bandeja', Icon: ListIcon },
  { to: '/incidents/new', label: 'Nueva', Icon: PlusIcon },
]

// El administrador no comunica incidencias: en lugar de "Nueva", su administración (spec frontend/008)
const adminItems: Item[] = [
  { to: '/admin', label: 'Administración', Icon: SettingsIcon },
  { to: '/inbox', label: 'Bandeja', Icon: ListIcon },
  { to: '/map', label: 'Mapa', Icon: MapIcon },
]

// El auditor solo lee la auditoría (spec frontend/019)
const auditorItems: Item[] = [
  { to: '/audit-logs', label: 'Auditoría', Icon: ListIcon },
]

const itemsOf: Record<Role, Item[]> = {
  CITIZEN: citizenItems, OPERATOR: operatorItems, TECHNICIAN: technicianItems, ADMIN: adminItems, AUDITOR: auditorItems,
}

// A partir de 100 se ve "99+"; el nombre accesible dice el número real (spec frontend/010, decisión 4)
const shortCount = (count: number) => (count > 99 ? '99+' : String(count))

export function TopNav({ user }: { user: User }) {
  const { count } = useUnreadCount()
  const { key } = useLocation()
  const [menu, setMenu] = useState({ key, open: false })
  const menuButton = useRef<HTMLButtonElement>(null)
  const menuId = useId()
  const initials = user.fullName.trim().split(/\s+/u, 2).map(part => Array.from(part)[0]).join('').toLocaleUpperCase('es')

  // También se pliega al navegar con el historial o con enlaces fuera de la cabecera.
  if (menu.key !== key) setMenu({ key, open: false })

  function closeMenu(restoreFocus = false) {
    if (!menu.open) return
    setMenu({ key, open: false })
    if (restoreFocus) menuButton.current?.focus()
  }

  function handleKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.key !== 'Escape' || !menu.open) return
    event.preventDefault()
    closeMenu(true)
  }

  return (
    <AppHeader>
      <nav className="up-nav" aria-label="Navegación principal" onKeyDown={handleKeyDown}
        onBlur={event => { if (!event.currentTarget.contains(event.relatedTarget)) closeMenu() }}>
        <button type="button" className="up-icon-button up-nav__menu" aria-label="Menú de navegación"
          aria-expanded={menu.open} aria-controls={menuId} ref={menuButton}
          onClick={() => setMenu({ key, open: !menu.open })}>
          <MenuIcon />
        </button>
        <div id={menuId} className="up-nav__destinations" data-open={menu.open}>
          {itemsOf[user.role].map(({ to, label, Icon }) => isNavigationAvailable(to) ? (
            <NavLink key={to} to={to} end className="up-nav__item" onClick={() => closeMenu(true)}>
              <Icon size={20} />
              <span>{label}</span>
            </NavLink>
          ) : (
            <button key={to} type="button" className="up-nav__item" disabled aria-label={`${label}: en preparación`}>
              <Icon size={20} />
              <span>{label}<small>En preparación</small></span>
            </button>
          ))}
        </div>
        <div className="up-nav__controls">
          <NavLink to="/notifications" end className="up-icon-button up-nav__alerts" aria-label={count ? `Avisos, ${count} sin leer` : 'Avisos'}>
            <BellIcon />
            {count ? <span className="up-nav__count" aria-hidden="true">{shortCount(count)}</span> : null}
          </NavLink>
          <ThemeToggle />
          <NavLink to="/profile" end className="up-nav__account" aria-label="Perfil" aria-describedby="account-role">
            <span className="up-nav__avatar" aria-hidden="true">{initials}</span>
            <span id="account-role" className="up-nav__role">{roleLabels[user.role]}</span>
          </NavLink>
        </div>
      </nav>
    </AppHeader>
  )
}
