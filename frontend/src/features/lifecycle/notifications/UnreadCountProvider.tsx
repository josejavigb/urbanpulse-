import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { useLocation } from 'react-router'
import { useSession } from '../../../session/context'
import { fetchUnreadCount } from './notificationsApi'
import { UnreadCountContext } from './unreadCount'

/**
 * El número de avisos sin leer de la sesión actual (spec frontend/010). Lo pide al montarse, al cambiar de ruta y con
 * refresh(). Solo cuenta la respuesta de la última petición enviada (decisión 2); si falla, se queda el último número
 * (decisión 5). El número va unido al usuario que lo pidió: con otra cuenta no se ve el de la anterior.
 */
export function UnreadCountProvider({ children }: { children: ReactNode }) {
  const { user } = useSession()
  const userId = user?.id ?? null
  const { pathname } = useLocation()
  const [known, setKnown] = useState<{ userId: number; count: number } | null>(null)
  const lastRequest = useRef(0)

  const refresh = useCallback(() => {
    if (userId === null) return
    const request = ++lastRequest.current
    fetchUnreadCount()
      .then(count => {
        if (request === lastRequest.current) setKnown({ userId, count })
      })
      .catch(() => undefined)
  }, [userId])

  useEffect(() => {
    refresh()
  }, [refresh, pathname])

  const count = known !== null && known.userId === userId ? known.count : null
  const value = useMemo(() => ({ count, refresh }), [count, refresh])
  return <UnreadCountContext.Provider value={value}>{children}</UnreadCountContext.Provider>
}
