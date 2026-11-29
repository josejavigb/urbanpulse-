import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../../../api/client'
import { relativeTime } from '../../../lib/format'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { notificationMessages } from './notificationMessages'
import { fetchNotifications, markNotificationRead } from './notificationsApi'
import type { Notification } from './notificationsApi'
import { useUnreadCount } from './unreadCount'
import './notifications.css'

// Abrir un aviso lo marca como leído sin esperar: si :read falla, se navega igual (decisión 1). Es idempotente, y al
// volver a la pantalla la lista se pide de nuevo. Si :read va bien, la campana vuelve a pedir el número (spec frontend/010)
function markRead(id: number | undefined, onRead: () => void) {
  if (id !== undefined) markNotificationRead(id).then(onRead, () => undefined)
}

// El texto, "Sin leer" (con texto, no solo el punto) y la fecha de un aviso
function content(notification: Notification) {
  return (
    <>
      <span className="up-notice__dot" aria-hidden="true" />
      <span className="up-notice__body">
        <span className="up-notice__message">{notification.message}</span>
        <span className="up-notice__meta">
          {notification.read ? null : <><span className="up-notice__unread">Sin leer</span> · </>}
          {notification.createdAt ? relativeTime(notification.createdAt) : null}
        </span>
      </span>
    </>
  )
}

/**
 * Mis avisos, en el orden de la API, con "Cargar más" mientras haya cursor (spec frontend/003, criterios 1 a 4). Sin
 * leer y leído se distinguen con texto, no solo con el punto. Cada aviso lleva al detalle de su incidencia.
 */
export function NotificationList() {
  const { refresh: refreshUnreadCount } = useUnreadCount()
  const [items, setItems] = useState<Notification[]>([])
  const [nextPageToken, setNextPageToken] = useState<string | null>(null)
  const [status, setStatus] = useState<'loading' | 'ready' | 'failed'>('loading')
  const [error, setError] = useState<UserMessage | null>(null)
  // El error de "Cargar más", junto al botón que lo provoca; con un cursor que el backend ya no acepta, se vuelve a
  // cargar desde el principio
  const [moreError, setMoreError] = useState<UserMessage | null>(null)
  const [cursorRejected, setCursorRejected] = useState(false)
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
        setError(messageForError(caught, notificationMessages))
        setStatus('failed')
      })
    return () => { active = false }
  }, [attempt])

  function retry() {
    setError(null)
    setMoreError(null)
    setCursorRejected(false)
    setItems([])
    setNextPageToken(null)
    setStatus('loading')
    setAttempt(value => value + 1)
  }

  async function loadMore() {
    if (!nextPageToken) return
    setLoadingMore(true)
    setMoreError(null)
    try {
      const page = await fetchNotifications(nextPageToken)
      setItems(current => [...current, ...(page.items ?? [])])
      setNextPageToken(page.nextPageToken ?? null)
    } catch (caught) {
      // Se conserva lo que ya se ve. Repetir con un cursor rechazado fallaría siempre: se ofrece volver a cargar
      setMoreError(messageForError(caught, notificationMessages))
      if (caught instanceof ApiError && caught.code === 'INVALID_PAGE_TOKEN') {
        setNextPageToken(null)
        setCursorRejected(true)
      }
    } finally {
      setLoadingMore(false)
    }
  }

  return (
    <section className="up-notices">
      {/* Región aria-live siempre presente para los textos de estado; los errores (Alert) ya son role="alert" */}
      <div aria-live="polite">
        {status === 'loading' ? <p className="up-notices__hint">Cargando avisos…</p> : null}
        {status === 'ready' && items.length === 0 ? <p className="up-notices__hint">No tienes avisos</p> : null}
      </div>
      {error ? <Alert message={error} /> : null}
      {status === 'failed' ? <Button variant="secondary" onClick={retry}>Reintentar</Button> : null}
      {items.length > 0 ? (
        <ul className="up-notices__list">
          {items.map((notification, index) => (
            <li key={notification.id ?? index} className={notification.read ? 'up-notice' : 'up-notice up-notice--unread'}>
              {notification.incidentId === undefined
                ? <div className="up-notice__row">{content(notification)}</div>
                : (
                  <Link className="up-notice__row" to={`/incidents/${notification.incidentId}`} onClick={() => markRead(notification.id, refreshUnreadCount)}>
                    {content(notification)}
                  </Link>
                )}
            </li>
          ))}
        </ul>
      ) : null}
      {moreError ? <Alert message={moreError} /> : null}
      {cursorRejected ? <Button variant="secondary" block onClick={retry}>Volver a cargar</Button> : null}
      {nextPageToken ? (
        <Button variant="secondary" block disabled={loadingMore} aria-busy={loadingMore || undefined} onClick={loadMore}>
          {loadingMore ? 'Cargando…' : 'Cargar más'}
        </Button>
      ) : null}
    </section>
  )
}
