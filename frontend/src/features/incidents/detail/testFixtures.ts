import { http, HttpResponse } from 'msw'
import { server } from '../../../test/server'

/** Datos explícitamente sintéticos; no se importan desde código de producción. */
export const incident = { id: 42, reporterId: 1, title: 'Farola apagada', description: 'La calle queda oscura.',
  categoryId: 7, latitude: 36.7213, longitude: -4.4214, locationSource: 'MANUAL',
  status: 'RESOLVED', priority: 'MEDIUM', createdAt: '2026-10-30T10:00:00Z', updatedAt: '2026-10-31T10:00:00Z' }
export const problem = (status: number, code: string) => HttpResponse.json({ status, code, detail: 'DETALLE INTERNO' }, { status })
export function installDetail() {
  server.use(http.get('*/api/v1/notifications/unread-count', () => HttpResponse.json({ unreadCount: 0 })),
    http.get('*/api/v1/incidents/42', () => HttpResponse.json(incident)),
    http.get('*/api/v1/categories', () => HttpResponse.json([{ id: 7, name: 'Alumbrado', active: true }])),
    http.get('*/api/v1/incidents/42/comments', () => HttpResponse.json({ items: [] })),
    http.get('*/api/v1/incidents/42/attachments', () => HttpResponse.json({ items: [] })),
    http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [] })),
    http.get('*/api/v1/incidents/42/priority-changes', () => HttpResponse.json({ items: [] })),
    http.get('*/api/v1/incidents/42/status-changes', () => HttpResponse.json({ items: [
      { id: 2, actor: { type: 'SYSTEM' }, fromStatus: 'RESOLVED', toStatus: 'CLOSED', reason: 'Cierre por plazo', createdAt: incident.updatedAt },
    ] })))
}
