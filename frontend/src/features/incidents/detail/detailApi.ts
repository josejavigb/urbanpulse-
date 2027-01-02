import { apiFetch } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import { messageForError } from '../../../lib/errors'
import { repeatableMessages } from '../../../lib/idempotencyKey'

// La prioridad es nula hasta que el operador la fija (spec lifecycle/004); reportCount solo lo recibe el personal (spec incidents/018).
export type Incident = Required<Omit<components['schemas']['IncidentResponse'], 'priority' | 'reportCount'>>
  & { priority?: components['schemas']['IncidentResponse']['priority'] | null; reportCount?: number | null }
// El contrato no marca los nulos: un reporte puede no tener descripción ni dirección (spec incidents/018).
type IncidentReportResponse = components['schemas']['IncidentReportResponse']
export type Report = Required<Omit<IncidentReportResponse, 'accuracyMeters' | 'description' | 'normalizedAddress'>>
  & { description?: string | null; normalizedAddress?: string | null }
export type IncidentSplit = Required<components['schemas']['IncidentSplitResponse']>
export type Comment = Required<components['schemas']['CommentResponse']>
export type Attachment = Required<components['schemas']['AttachmentResponse']>
// El contrato no marca los nulos: el nombre, el rol y el motivo dependen de quién mira (spec lifecycle/023).
type ActorResponse = components['schemas']['ActorResponse']
export type ChangeActor = Required<Pick<ActorResponse, 'type'>>
  & { name?: ActorResponse['name'] | null; role?: ActorResponse['role'] | null }
type StatusChangeResponse = components['schemas']['StatusChangeResponse']
export type StatusChange = Required<Omit<StatusChangeResponse, 'actor' | 'reason'>>
  & { actor: ChangeActor; reason?: StatusChangeResponse['reason'] | null }
export type Category = components['schemas']['CategoryResponse']
export type Assignment = components['schemas']['AssignmentResponse']
export type Department = components['schemas']['DepartmentResponse']
type PriorityChangeResponse = components['schemas']['PriorityChangeResponse']
export type PriorityChange = Required<Omit<PriorityChangeResponse, 'actor' | 'oldPriority' | 'reason'>>
  & { actor: ChangeActor; oldPriority?: PriorityChangeResponse['oldPriority'] | null; reason?: PriorityChangeResponse['reason'] | null }
export type CursorResult<T> = Omit<components['schemas']['CursorPageCommentResponse'], 'items'> & { items?: T[] }

// Tipos que admite el backend (JPEG, PNG, MP4); los comparten el detalle y el alta (spec frontend/006).
export const ALLOWED_ATTACHMENT_TYPES = ['image/jpeg', 'image/png', 'video/mp4']

export function errorMessage(error: unknown) {
  return messageForError(error, {
    INCIDENT_NOT_FOUND: { title: 'No se ha encontrado la incidencia.', detail: 'Puede que no exista o que no puedas verla.' },
    ATTACHMENT_NOT_FOUND: { title: 'No se ha encontrado el archivo.' },
    ATTACHMENT_STORAGE_UNAVAILABLE: { title: 'El almacén de archivos no está disponible.', detail: 'Vuelve a intentarlo más tarde.' },
    INCIDENT_NOT_ACCEPTING_COMMENTS: { title: 'Esta incidencia ya no admite comentarios.', detail: 'Actualiza para ver su estado.' },
    INCIDENT_NOT_ACCEPTING_ATTACHMENTS: { title: 'Esta incidencia ya no admite archivos.', detail: 'Actualiza para ver su estado.' },
    PAYLOAD_TOO_LARGE: { title: 'El archivo supera los 20 MB.' },
    ATTACHMENT_TYPE_NOT_ALLOWED: { title: 'Elige una imagen JPEG, PNG o un vídeo MP4.' },
    ATTACHMENT_QUOTA_EXCEEDED: { title: 'Has llegado al límite de archivos.', detail: 'Hay un máximo por incidencia y otro por día.' },
    ATTACHMENT_UPLOAD_EXPIRED: { title: 'La subida anterior ha caducado.', detail: 'Vuelve a subir el archivo.' },
    ATTACHMENT_UPLOAD_FAILED: { title: 'No se ha podido guardar el archivo.', detail: 'Puedes volver a intentarlo.' },
    ATTACHMENT_UPLOAD_NOT_FOUND: { title: 'No consta esa subida.', detail: 'Vuelve a subir el archivo.' },
    IDEMPOTENCY_KEY_IN_PROGRESS: repeatableMessages.IDEMPOTENCY_KEY_IN_PROGRESS,
    // En un archivo, dos distintos con la misma huella: la clave ya se ha descartado
    IDEMPOTENCY_KEY_REUSED: { title: 'No se ha podido enviar.', detail: 'Vuelve a intentarlo.' },
    INVALID_PAGE_TOKEN: { title: 'La lista ha cambiado.', detail: 'Vuelve a cargarla desde el principio.' },
  })
}

export const detailApi = {
  find: (id: number, signal?: AbortSignal) => apiFetch<Incident>(`/api/v1/incidents/${id}`, { signal }),
  categories: (signal?: AbortSignal) => apiFetch<Category[]>('/api/v1/categories', { signal }),
  assignments: (id: number, signal?: AbortSignal) => apiFetch<CursorResult<Assignment>>(`/api/v1/incidents/${id}/assignments?pageSize=1`, { signal }),
  department: (id: number, signal?: AbortSignal) => apiFetch<Department>(`/api/v1/departments/${id}`, { signal }),
  comment: (id: number, body: string) => apiFetch<Comment>(`/api/v1/incidents/${id}/comments`, {
    method: 'POST', body: { body } satisfies components['schemas']['CommentCreateRequest'],
  }),
  split: (id: number, reportId: number, reason: string, key: string) => apiFetch<IncidentSplit>(`/api/v1/incidents/${id}:split`, {
    method: 'POST', body: { reportId, reason } satisfies components['schemas']['SplitIncidentRequest'], headers: { 'Idempotency-Key': key },
  }),
}
