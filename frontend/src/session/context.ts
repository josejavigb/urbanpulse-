import { createContext, useContext } from 'react'
import type { components } from '../api/generated/api'
import type { UserMessage } from '../lib/errors'
import type { Role } from '../lib/labels'

export type User = Required<Omit<components['schemas']['UserResponse'], 'role'>> & { role: Role }

export type Session = {
  /** loading mientras recupera la sesión guardada al arrancar */
  status: 'loading' | 'anonymous' | 'authenticated'
  user: User | null
  /** Aviso para la pantalla de entrar, por ejemplo "Tu sesión ha caducado." */
  notice: UserMessage | null
  /** true después de "Salir": al volver a entrar no se recupera la ruta en la que estaba */
  loggedOut: boolean
  login: (email: string, password: string) => Promise<User>
  register: (fullName: string, email: string, password: string) => Promise<User>
  logout: () => void
}

export const SessionContext = createContext<Session | null>(null)

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (!session) throw new Error('useSession necesita un SessionProvider por encima')
  return session
}
