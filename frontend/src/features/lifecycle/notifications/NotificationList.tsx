import { useEffect, useId, useRef, useState } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../../../api/client'
import { relativeTime } from '../../../lib/format'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { notificationMessages } from './notificationMessages'
import { fetchNotifications, markNotificationRead } from './notificationsApi'
import type { Notification, NotificationDateFilter } from './notificationsApi'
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

const NO_FILTER: NotificationDateFilter = { createdFrom: '', createdTo: '' }
const RANGE_ERROR = 'La fecha de inicio no puede ser posterior a la de fin'

/**
 * Mis avisos, en el orden de la API, con "Cargar más" mientras haya cursor (spec frontend/003, criterios 1 a 4). Sin
 * leer y leído se distinguen con texto, no solo con el punto. Cada aviso lleva al detalle de su incidencia. "Desde" y
 * "Hasta" filtran por días en el servidor al cambiar y vuelven a la primera página (spec lifecycle/019, decisión 7).
 */
export function NotificationList() {
  const { refresh: refreshUnreadCount } = useUnreadCount()
  const [filter, setFilter] = useState<NotificationDateFilter>(NO_FILTER)
  const fromRef = useRef<HTMLInputElement>(null)
  // Sube al cambiar el filtro o reintentar: una página de "Cargar más" pedida antes ya no es de esta lista
  const generation = useRef(0)
  const rangeErrorId = useId()
  const filtered = filter.createdFrom !== '' || filter.createdTo !== ''
  // Las fechas AAAA-MM-DD se comparan bien como texto
  const rangeInvalid = filter.createdFrom !== '' && filter.createdTo !== '' && filter.createdFrom > filter.createdTo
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
    if (rangeInvalid) return
    let active = true
    fetchNotifications(undefined, filter)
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
  }, [attempt, filter, rangeInvalid])

  // Cambiar el filtro empieza de cero, como "Reintentar"
  function changeFilter(next: NotificationDateFilter) {
    generation.current += 1
    setLoadingMore(false)
    setFilter(next)
    setError(null)
    setMoreError(null)
    setCursorRejected(false)
    setItems([])
    setNextPageToken(null)
    setStatus('loading')
  }

  function clearFilter() {
    changeFilter(NO_FILTER)
    fromRef.current?.focus()
  }

  function retry() {
    generation.current += 1
    setLoadingMore(false)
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
    const requested = generation.current
    setLoadingMore(true)
    setMoreError(null)
    try {
      const page = await fetchNotifications(nextPageToken, filter)
      if (requested !== generation.current) return
      setItems(current => [...current, ...(page.items ?? [])])
      setNextPageToken(page.nextPageToken ?? null)
    } catch (caught) {
      if (requested !== generation.current) return
      // Se conserva lo que ya se ve. Repetir con un cursor rechazado fallaría siempre: se ofrece volver a cargar
      setMoreError(messageForError(caught, notificationMessages))
      if (caught instanceof ApiError && caught.code === 'INVALID_PAGE_TOKEN') {
        setNextPageToken(null)
        setCursorRejected(true)
      }
    } finally {
      if (requested === generation.current) setLoadingMore(false)
    }
  }

  return (
    <section className="up-notices">
      <div className="up-notices__filter">
        <label className="up-field">
          <span className="up-field__label">Desde</span>
          <input ref={fromRef} className="up-field__control" type="date" value={filter.createdFrom}
            aria-invalid={rangeInvalid ? true : undefined} aria-describedby={rangeInvalid ? rangeErrorId : undefined}
            onChange={event => changeFilter({ ...filter, createdFrom: event.target.value })} />
        </label>
        <label className="up-field">
          <span className="up-field__label">Hasta</span>
          <input className="up-field__control" type="date" value={filter.createdTo}
            aria-describedby={rangeInvalid ? rangeErrorId : undefined}
            onChange={event => changeFilter({ ...filter, createdTo: event.target.value })} />
        </label>
        {filtered ? <Button variant="secondary" onClick={clearFilter}>Quitar filtro</Button> : null}
        {rangeInvalid ? <p id={rangeErrorId} role="alert" className="up-notices__filter-error">{RANGE_ERROR}</p> : null}
      </div>
      {/* Región aria-live siempre presente para los textos de estado; los errores (Alert) ya son role="alert" */}
      <div aria-live="polite">
        {status === 'loading' && !rangeInvalid ? <p className="up-notices__hint">Cargando avisos…</p> : null}
        {status === 'ready' && items.length === 0
          ? <p className="up-notices__hint">{filtered ? 'No tienes avisos en esas fechas' : 'No tienes avisos'}</p>
          : null}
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
