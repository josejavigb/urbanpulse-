import { describe, expect, it } from 'vitest'
import { hasExpiredSession, loadSession, saveSession } from './storage'

describe('sesión guardada', () => {
  it('una sesión bien formada cuya hora ha pasado está caducada', () => {
    saveSession('token', 3600, Date.now() - 2 * 3600 * 1000)

    expect(loadSession()).toBeNull()
    expect(hasExpiredSession()).toBe(true)
  })

  it('un valor mal formado no cuenta como sesión ni como sesión caducada', () => {
    sessionStorage.setItem('urbanpulse.session', 'token-suelto-de-otra-version')

    expect(loadSession()).toBeNull()
    expect(hasExpiredSession()).toBe(false)
  })
})
