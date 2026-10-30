// La sesión en sessionStorage (spec frontend/001): sobrevive a recargar y se borra al cerrar la pestaña.
// Solo el token y su caducidad; el usuario se vuelve a pedir a /users/me.
const KEY = 'urbanpulse.session'

export type StoredSession = { token: string; expiresAt: number }

export function saveSession(token: string, expiresInSeconds: number, now: number = Date.now()): StoredSession {
  const session = { token, expiresAt: now + expiresInSeconds * 1000 }
  sessionStorage.setItem(KEY, JSON.stringify(session))
  return session
}

/** La sesión guardada, o null si no hay, está mal formada o ha caducado. */
export function loadSession(now: number = Date.now()): StoredSession | null {
  try {
    const value: unknown = JSON.parse(sessionStorage.getItem(KEY) ?? 'null')
    if (value && typeof value === 'object' && 'token' in value && 'expiresAt' in value
      && typeof value.token === 'string' && typeof value.expiresAt === 'number' && value.expiresAt > now) {
      return { token: value.token, expiresAt: value.expiresAt }
    }
  } catch {
    // Un valor que no es JSON cuenta como sin sesión
  }
  return null
}

/** Si hay una sesión guardada que ya ha caducado (por ejemplo, al volver al día siguiente y recargar). */
export function hasExpiredSession(now: number = Date.now()): boolean {
  return sessionStorage.getItem(KEY) !== null && loadSession(now) === null
}

export function clearSession(): void {
  sessionStorage.removeItem(KEY)
}
