import { createContext, useContext } from 'react'

export type UnreadCount = {
  /** Avisos sin leer del usuario actual, según la API; null mientras no se conoce */
  count: number | null
  /** Vuelve a pedir el número a la API */
  refresh: () => void
}

// Sin proveedor (una pantalla suelta en un test), no hay número y refresh no hace nada
export const UnreadCountContext = createContext<UnreadCount>({ count: null, refresh: () => undefined })

export function useUnreadCount(): UnreadCount {
  return useContext(UnreadCountContext)
}
