import { useLayoutEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { ThemeContext, type Theme } from './theme'

const storageKey = 'urbanpulse.appearance'
const systemPreference = '(prefers-color-scheme: dark)'

function initialTheme(): Theme {
  try {
    const saved = localStorage.getItem(storageKey)
    if (saved === 'light' || saved === 'dark') return saved
  } catch {
    // Si el navegador bloquea el almacenamiento, se sigue usando el tema del sistema.
  }
  return window.matchMedia?.(systemPreference).matches ? 'dark' : 'light'
}

export function ThemeProvider({ children }: { children: ReactNode }) {
  const [theme, setTheme] = useState(initialTheme)

  useLayoutEffect(() => {
    document.documentElement.dataset.theme = theme
  }, [theme])

  function toggleTheme() {
    const next = theme === 'light' ? 'dark' : 'light'
    setTheme(next)
    try {
      localStorage.setItem(storageKey, next)
    } catch {
      // La elección permanece activa mientras la aplicación siga abierta.
    }
  }

  return <ThemeContext.Provider value={{ theme, toggleTheme }}>{children}</ThemeContext.Provider>
}
