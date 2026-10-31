import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'

type Schemas = components['schemas']
export type Notification = Schemas['NotificationResponse']
export type NotificationPage = Schemas['CursorPageNotificationResponse']
type EmailPreference = Schemas['NotificationPreferenceResponse']

/** Mis avisos, del más reciente al más antiguo (spec frontend/003). Sin pageToken, la primera página. */
export function fetchNotifications(pageToken?: string): Promise<NotificationPage> {
  const query = pageToken ? `?pageToken=${encodeURIComponent(pageToken)}` : ''
  return apiFetch<NotificationPage>(`/api/v1/notifications${query}`)
}

/** Idempotente: marcar uno ya leído responde igual. */
export function markNotificationRead(id: number): Promise<Notification> {
  return apiFetch<Notification>(`/api/v1/notifications/${id}:read`, { method: 'POST' })
}

export function fetchEmailPreference(): Promise<EmailPreference> {
  return apiFetch<EmailPreference>('/api/v1/notification-preferences')
}

export function updateEmailPreference(emailEnabled: boolean): Promise<EmailPreference> {
  const body: Schemas['NotificationPreferenceRequest'] = { emailEnabled }
  return apiFetch<EmailPreference>('/api/v1/notification-preferences', { method: 'PUT', body })
}
