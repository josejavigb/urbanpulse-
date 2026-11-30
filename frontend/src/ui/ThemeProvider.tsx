import { useLayoutEffect, useState, useSyncExternalStore } from 'react'
import type { ReactNode } from 'react'
import { ThemeContext, type Theme } from './theme'

const storageKey = 'urbanpulse.appearance'
const systemPreference = '(prefers-color-scheme: dark)'

function readPreference(): Theme | null {
  try {
    const saved = localStorage.getItem(storageKey)
    if (saved === 'light' || saved === 'dark') return saved
  } catch {
    // Si el navegador bloquea el almacenamiento, se sigue usando el tema del sistema.
  }
  return null
}

function subscribeToColorScheme(onChange: () => void) {
  const query = window.matchMedia?.(systemPreference)
  query?.addEventListener('change', onChange)
  return () => query?.removeEventListener('change', onChange)
}

export function ThemeProvider({ children }: { children: ReactNode }) {
  const [preference, setPreference] = useState(readPreference)
  const theme = useSyncExternalStore(subscribeToColorScheme, () =>
    preference ?? (window.matchMedia?.(systemPreference).matches ? 'dark' : 'light'),
  )

  useLayoutEffect(() => {
    document.documentElement.dataset.theme = theme
    const meta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
    const color = meta?.dataset[theme]
    if (meta && color) meta.content = color
  }, [theme])

  function toggleTheme() {
    const next = theme === 'light' ? 'dark' : 'light'
    setPreference(next)
    try {
      localStorage.setItem(storageKey, next)
    } catch {
      // La elección permanece activa mientras la aplicación siga abierta.
    }
  }

  return <ThemeContext.Provider value={{ theme, toggleTheme }}>{children}</ThemeContext.Provider>
}
