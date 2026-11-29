import { MoonIcon, SunIcon } from './icons'
import { useTheme } from './theme'
import './ui.css'

export function ThemeToggle() {
  const { theme, toggleTheme } = useTheme()
  const dark = theme === 'dark'

  return (
    <button type="button" className="up-icon-button" aria-label="Modo oscuro" aria-pressed={dark} onClick={toggleTheme}>
      {dark ? <SunIcon /> : <MoonIcon />}
    </button>
  )
}
