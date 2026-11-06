import { BackIcon, PulseIcon } from './icons'
import './ui.css'

type Props = { title: string; onBack?: () => void; roleLabel?: string }

export function AppHeader({ title, onBack, roleLabel }: Props) {
  return (
    <header className="up-header">
      <span className="up-header__brand"><PulseIcon size={18} />UrbanPulse</span>
      <div className="up-header__screen">
        {onBack && <button type="button" className="up-header__back" onClick={onBack} aria-label="Volver"><BackIcon /></button>}
        <h1 className="up-header__title">{title}</h1>
      </div>
      {roleLabel ? <span className="up-header__role">{roleLabel}</span> : null}
    </header>
  )
}
