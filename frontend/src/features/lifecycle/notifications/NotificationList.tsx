import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../../../api/client'
import { relativeTime } from '../../../lib/format'
import { messageFor } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { notificationMessages } from './notificationMessages'
import { fetchNotifications, markNotificationRead } from './notificationsApi'
import type { Notification } from './notificationsApi'
import './notifications.css'

// Abrir un aviso lo marca como leído sin esperar: si :read falla, se navega igual (decisión 1). Es idempotente, y al
// volver a la pantalla la lista se pide de nuevo
function markRead(id?: number) {
  if (id !== undefined) markNotificationRead(id).catch(() => undefined)
}

function messageOf(error: unknown): UserMessage {
  return messageFor(error instanceof ApiError ? error.code : 'REQUEST_FAILED', notificationMessages)
}

/**
 * Mis avisos, en el orden de la API, con "Cargar más" mientras haya cursor (spec frontend/003, criterios 1 a 4). Sin
 * leer y leído se distinguen con texto, no solo con el punto. Cada aviso lleva al detalle de su incidencia.
 */
export function NotificationList() {
  const [items, setItems] = useState<Notification[]>([])
  const [nextPageToken, setNextPageToken] = useState<string | null>(null)
  const [status, setStatus] = useState<'loading' | 'ready' | 'failed'>('loading')
  const [error, setError] = useState<UserMessage | null>(null)
  const [loadingMore, setLoadingMore] = useState(false)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let active = true
    fetchNotifications()
      .then(page => {
        if (!active) return
        setItems(page.items ?? [])
        setNextPageToken(page.nextPageToken ?? null)
        setStatus('ready')
      })
      .catch((caught: unknown) => {
        if (!active) return
        setError(messageOf(caught))
        setStatus('failed')
      })
    return () => { active = false }
  }, [attempt])

  function retry() {
    setError(null)
    setStatus('loading')
    setAttempt(value => value + 1)
  }

  async function loadMore() {
    if (!nextPageToken) return
    setLoadingMore(true)
    setError(null)
    try {
      const page = await fetchNotifications(nextPageToken)
      setItems(current => [...current, ...(page.items ?? [])])
      setNextPageToken(page.nextPageToken ?? null)
    } catch (caught) {
      // Se conserva lo que ya se ve; "Cargar más" sigue disponible
      setError(messageOf(caught))
    } finally {
      setLoadingMore(false)
    }
  }

  return (
    <section className="up-notices">
      {/* Región aria-live siempre presente: el lector de pantalla anuncia lo que aparece dentro */}
      <div aria-live="polite">
        {status === 'loading' ? <p className="up-notices__hint">Cargando avisos…</p> : null}
        {status === 'ready' && items.length === 0 ? <p className="up-notices__hint">No tienes avisos</p> : null}
        {error ? <Alert message={error} /> : null}
      </div>
      {status === 'failed' ? <Button variant="secondary" onClick={retry}>Reintentar</Button> : null}
      {items.length > 0 ? (
        <ul className="up-notices__list">
          {items.map((notification, index) => (
            <li key={notification.id ?? index} className={notification.read ? 'up-notice' : 'up-notice up-notice--unread'}>
              <Link
                className="up-notice__row"
                to={`/incidents/${notification.incidentId}`}
                onClick={() => markRead(notification.id)}
              >
                <span className="up-notice__dot" aria-hidden="true" />
                <span className="up-notice__body">
                  <span className="up-notice__message">{notification.message}</span>
                  <span className="up-notice__meta">
                    {notification.read ? null : <><span className="up-notice__unread">Sin leer</span> · </>}
                    {notification.createdAt ? relativeTime(notification.createdAt) : null}
                  </span>
                </span>
              </Link>
            </li>
          ))}
        </ul>
      ) : null}
      {nextPageToken ? (
        <Button variant="secondary" block disabled={loadingMore} aria-busy={loadingMore || undefined} onClick={loadMore}>
          {loadingMore ? 'Cargando…' : 'Cargar más'}
        </Button>
      ) : null}
    </section>
  )
}
