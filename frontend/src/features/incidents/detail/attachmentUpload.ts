import { ApiError, apiFetch, apiFetchWithStatus } from '../../../api/client'
import type { components } from '../../../api/generated/api'
import { newIdempotencyKey } from '../../../lib/idempotencyKey'
import type { Attachment } from './detailApi'

/** Subida de un adjunto con su Idempotency-Key (spec frontend/024): la usan el detalle, la ficha y el alta. */
export type UploadResult = { kind: 'added'; attachment: Attachment } | { kind: 'pending' }

/** El aviso de un 202: el archivo ha llegado, pero todavía no consta como guardado. */
export const PENDING_UPLOAD = { title: 'Recibido, se está terminando de guardar.' }

// ponytail: la clave vive en memoria, por huella del archivo, y se pierde al recargar la página. Mejora: sessionStorage.
const keys = new Map<string, string>()

// Sin lastModified, que en Android cambia cada vez que se elige el archivo
const fingerprint = (incidentId: number, file: File) => `${incidentId}:${file.name}:${file.size}:${file.type}`

/**
 * La clave se conserva si repetir puede dar el mismo resultado; un 4xx la descarta, salvo el del envío en curso y el
 * 401: con la sesión caducada el servidor no ha hecho nada, y la subida anterior pudo guardarse.
 */
function forgetIfRejected(id: string, failure: unknown) {
  if (failure instanceof ApiError && failure.status >= 400 && failure.status < 500 && failure.status !== 401
    && failure.code !== 'IDEMPOTENCY_KEY_IN_PROGRESS') {
    keys.delete(id)
  }
}

export async function uploadAttachment(incidentId: number, file: File): Promise<UploadResult> {
  const id = fingerprint(incidentId, file)
  const key = keys.get(id) ?? newIdempotencyKey()
  keys.set(id, key)
  const body = new FormData()
  body.append('file', file)
  try {
    const response = await apiFetchWithStatus<Attachment>(`/api/v1/incidents/${incidentId}/attachments`,
      { method: 'POST', body, headers: { 'Idempotency-Key': key } })
    if (response.status === 202) return { kind: 'pending' }
    keys.delete(id)
    return { kind: 'added', attachment: response.body }
  } catch (failure) {
    forgetIfRejected(id, failure)
    throw failure
  }
}

/** Pregunta cómo terminó una subida pendiente, sin reenviar el archivo. */
export async function checkUpload(incidentId: number, file: File): Promise<UploadResult> {
  const id = fingerprint(incidentId, file)
  const key = keys.get(id)
  if (!key) throw new ApiError(404, 'ATTACHMENT_UPLOAD_NOT_FOUND')
  let upload: components['schemas']['AttachmentUploadResponse']
  try {
    upload = await apiFetch(`/api/v1/incidents/${incidentId}/attachment-uploads/${key}`)
  } catch (failure) {
    forgetIfRejected(id, failure)
    throw failure
  }
  if (upload.status === 'AVAILABLE') {
    keys.delete(id)
    return { kind: 'added', attachment: upload.attachment as Attachment }
  }
  if (upload.status === 'EXPIRED') {
    keys.delete(id)
    throw new ApiError(409, 'ATTACHMENT_UPLOAD_EXPIRED')
  }
  // La consulta ha respondido bien (200): la subida ha fallado y se repite con la misma clave
  if (upload.status === 'FAILED') throw new ApiError(200, 'ATTACHMENT_UPLOAD_FAILED')
  return { kind: 'pending' }
}

/** Solo para los tests: olvida las claves guardadas, que si no pasarían de un test a otro. */
export function resetUploadKeys() {
  keys.clear()
}
