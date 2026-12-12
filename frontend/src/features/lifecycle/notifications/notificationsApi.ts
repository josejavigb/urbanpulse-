import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'

type Schemas = components['schemas']
export type Notification = Schemas['NotificationResponse']
export type NotificationPage = Schemas['CursorPageNotificationResponse']
type EmailPreference = Schemas['NotificationPreferenceResponse']

/** Días de creación, AAAA-MM-DD de Málaga, los dos incluidos; vacío es sin límite (spec lifecycle/019). */
export type NotificationDateFilter = { createdFrom: string; createdTo: string }

/**
 * Mis avisos, del más reciente al más antiguo (spec frontend/003). Sin pageToken, la primera página. El filtro por días
 * no viaja en el cursor: se manda con cada página (spec lifecycle/019, decisión 4).
 */
export function fetchNotifications(pageToken?: string, filter?: NotificationDateFilter): Promise<NotificationPage> {
  const params = new URLSearchParams()
  if (filter?.createdFrom) params.set('createdFrom', filter.createdFrom)
  if (filter?.createdTo) params.set('createdTo', filter.createdTo)
  if (pageToken) params.set('pageToken', pageToken)
  const query = params.toString()
  return apiFetch<NotificationPage>(`/api/v1/notifications${query ? `?${query}` : ''}`)
}

/** Idempotente: marcar uno ya leído responde igual. */
export function markNotificationRead(id: number): Promise<Notification> {
  return apiFetch<Notification>(`/api/v1/notifications/${id}:read`, { method: 'POST' })
}

/** Cuántos avisos del usuario actual siguen sin leer, en total (spec lifecycle/009). */
export async function fetchUnreadCount(): Promise<number> {
  const response = await apiFetch<Schemas['UnreadNotificationCountResponse']>('/api/v1/notifications/unread-count')
  return response.unreadCount ?? 0
}

export function fetchEmailPreference(): Promise<EmailPreference> {
  return apiFetch<EmailPreference>('/api/v1/notification-preferences')
}

export function updateEmailPreference(emailEnabled: boolean): Promise<EmailPreference> {
  const body: Schemas['NotificationPreferenceRequest'] = { emailEnabled }
  return apiFetch<EmailPreference>('/api/v1/notification-preferences', { method: 'PUT', body })
}
