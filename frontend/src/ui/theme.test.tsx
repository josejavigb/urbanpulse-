import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useTheme } from './theme'
import { ThemeProvider } from './ThemeProvider'

function ThemeProbe() {
  const { theme, toggleTheme } = useTheme()
  return <button onClick={toggleTheme}>{theme}</button>
}

class TestColorScheme extends EventTarget {
  matches: boolean

  constructor(matches: boolean) {
    super()
    this.matches = matches
  }

  change(matches: boolean) {
    this.matches = matches
    this.dispatchEvent(new Event('change'))
  }
}

function openApp(systemDark: boolean) {
  const query = new TestColorScheme(systemDark)
  const add = vi.spyOn(query, 'addEventListener')
  const remove = vi.spyOn(query, 'removeEventListener')
  vi.stubGlobal('matchMedia', vi.fn(() => query))
  return { ...render(<ThemeProvider><ThemeProbe /></ThemeProvider>), query, add, remove }
}

const themeColor = () => document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')

beforeEach(() => {
  const meta = document.createElement('meta')
  meta.name = 'theme-color'
  meta.dataset.light = '#EFF4F0'
  meta.dataset.dark = '#0D202A'
  document.head.append(meta)
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  themeColor()?.remove()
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

  it('actualiza el tema y el color del navegador al cambiar el sistema sin elección guardada', () => {
    const { query } = openApp(false)
    expect(themeColor()?.content).toBe('#EFF4F0')

    act(() => query.change(true))
    expect(screen.getByRole('button', { name: 'dark' })).toBeInTheDocument()
    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(themeColor()?.content).toBe('#0D202A')

    act(() => query.change(false))
    expect(document.documentElement.dataset.theme).toBe('light')
    expect(themeColor()?.content).toBe('#EFF4F0')
    expect(localStorage.getItem('urbanpulse.appearance')).toBeNull()
  })

  it('conserva la elección explícita y el color del navegador cuando cambia el sistema', async () => {
    const { query } = openApp(false)
    act(() => query.change(true))
    await userEvent.click(screen.getByRole('button', { name: 'dark' }))

    act(() => query.change(false))
    act(() => query.change(true))
    expect(document.documentElement.dataset.theme).toBe('light')
    expect(themeColor()?.content).toBe('#EFF4F0')
    expect(localStorage.getItem('urbanpulse.appearance')).toBe('light')
  })

  it('retira del sistema el mismo listener al desmontar', () => {
    const { add, remove, unmount } = openApp(false)
    expect(add).toHaveBeenCalledTimes(1)
    const listener = add.mock.calls[0][1]
    unmount()
    expect(remove).toHaveBeenCalledExactlyOnceWith('change', listener)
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
    const { query } = openApp(true)
    await userEvent.click(screen.getByRole('button', { name: 'dark' }))
    act(() => query.change(false))
    act(() => query.change(true))
    expect(document.documentElement.dataset.theme).toBe('light')
  })
})
