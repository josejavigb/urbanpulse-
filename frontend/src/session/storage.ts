// La sesión en sessionStorage (spec frontend/001): sobrevive a recargar y se borra al cerrar la pestaña.
// Solo el token y su caducidad; el usuario se vuelve a pedir a /users/me.
const KEY = 'urbanpulse.session'

export type StoredSession = { token: string; expiresAt: number }

export function saveSession(token: string, expiresInSeconds: number, now: number = Date.now()): StoredSession {
  const session = { token, expiresAt: now + expiresInSeconds * 1000 }
  sessionStorage.setItem(KEY, JSON.stringify(session))
  return session
}

// Lo guardado, si tiene la forma de una sesión; un valor que no es JSON o le faltan campos cuenta como sin sesión
function readStored(): StoredSession | null {
  try {
    const value: unknown = JSON.parse(sessionStorage.getItem(KEY) ?? 'null')
    if (value && typeof value === 'object' && 'token' in value && 'expiresAt' in value
      && typeof value.token === 'string' && typeof value.expiresAt === 'number') {
      return { token: value.token, expiresAt: value.expiresAt }
    }
  } catch {
    // Sin sesión
  }
  return null
}

/** La sesión guardada, o null si no hay, está mal formada o ha caducado. */
export function loadSession(now: number = Date.now()): StoredSession | null {
  const stored = readStored()
  return stored && stored.expiresAt > now ? stored : null
}

/** Si hay una sesión guardada que ya ha caducado (por ejemplo, al volver al día siguiente y recargar). */
export function hasExpiredSession(now: number = Date.now()): boolean {
  const stored = readStored()
  return stored !== null && stored.expiresAt <= now
}

export function clearSession(): void {
  sessionStorage.removeItem(KEY)
}
