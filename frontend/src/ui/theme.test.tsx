import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { useTheme } from './theme'
import { ThemeProvider } from './ThemeProvider'

function ThemeProbe() {
  const { theme, toggleTheme } = useTheme()
  return <button onClick={toggleTheme}>{theme}</button>
}

function openApp(systemDark: boolean) {
  vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: systemDark })))
  return render(<ThemeProvider><ThemeProbe /></ThemeProvider>)
}

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  delete document.documentElement.dataset.theme
})

describe('preferencia de apariencia', () => {
  it.each([[false, 'light'], [true, 'dark']] as const)('usa la preferencia del sistema (%s)', (systemDark, theme) => {
    openApp(systemDark)
    expect(document.documentElement.dataset.theme).toBe(theme)
  })

  it('ignora una preferencia guardada que no reconoce', () => {
    localStorage.setItem('urbanpulse.appearance', 'unknown')
    openApp(true)
    expect(document.documentElement.dataset.theme).toBe('dark')
  })

  it('aplica al abrir la app la elección guardada por el usuario', async () => {
    const first = openApp(false)
    await userEvent.click(screen.getByRole('button', { name: 'light' }))
    expect(document.documentElement.dataset.theme).toBe('dark')
    first.unmount()
    openApp(false)
    expect(document.documentElement.dataset.theme).toBe('dark')
  })

  it('permite cambiar el tema aunque el almacenamiento esté bloqueado', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw new Error('blocked') })
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('blocked') })
    openApp(true)
    await userEvent.click(screen.getByRole('button', { name: 'dark' }))
    expect(document.documentElement.dataset.theme).toBe('light')
  })
})
