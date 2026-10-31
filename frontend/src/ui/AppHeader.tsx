import { BackIcon, PulseIcon } from './icons'
import './ui.css'

type Props = { title: string; onBack?: () => void; roleLabel?: string }

export function AppHeader({ title, onBack, roleLabel }: Props) {
  return (
    <header className="up-header">
      {onBack
        ? <button type="button" className="up-header__back" onClick={onBack} aria-label="Volver"><BackIcon /></button>
        : <PulseIcon />}
      <h1 className="up-header__title">{title}</h1>
      {roleLabel ? <span className="up-header__role">{roleLabel}</span> : null}
    </header>
  )
}
