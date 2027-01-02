import { loadSession } from '../session/storage'

/** Un elemento de errors[] del ProblemDetail de validación (field es null si la restricción es de todo el objeto). */
export type FieldViolation = { field: string | null; message: string }

/**
 * Un error de la API con el code de su ProblemDetail (ADR-0008). La interfaz elige qué mostrar por el code, nunca por
 * el texto. Sin ProblemDetail, el code es REQUEST_FAILED; si ni siquiera hay respuesta, NETWORK_ERROR.
 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly errors: FieldViolation[]
  readonly requestId?: string

  constructor(status: number, code: string, errors: FieldViolation[] = [], requestId?: string) {
    super(code)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.errors = errors
    this.requestId = requestId
  }
}

type Listener = () => void
const unauthorizedListeners = new Set<Listener>()

/** Avisa cuando una petición con sesión responde 401: la sesión ha caducado o el token ya no vale. */
export function onUnauthorized(listener: Listener): () => void {
  unauthorizedListeners.add(listener)
  return () => { unauthorizedListeners.delete(listener) }
}

type Options = {
  method?: string; body?: unknown; signal?: AbortSignal
  /** Las de una operación concreta, como Idempotency-Key. No pisan Accept, el token de la sesión ni el Content-Type del JSON. */
  headers?: Record<string, string>
}

async function send(path: string, { method = 'GET', body, signal, headers: own }: Options, accept: string): Promise<Response> {
  const token = loadSession()?.token
  const headers = new Headers(own)
  headers.set('Accept', accept)
  if (token) headers.set('Authorization', `Bearer ${token}`)
  let payload: BodyInit | undefined
  if (body instanceof FormData) {
    payload = body
  } else if (body !== undefined) {
    headers.set('Content-Type', 'application/json')
    payload = JSON.stringify(body)
  }
  let response: Response
  try {
    response = await fetch(new URL(path, window.location.origin), { method, headers, body: payload, signal })
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error
    throw new ApiError(0, 'NETWORK_ERROR')
  }
  if (!response.ok) {
    // Solo si el token es el de la sesión actual: un 401 tardío de una sesión anterior no cierra la nueva
    if (response.status === 401 && token && token === loadSession()?.token) unauthorizedListeners.forEach(listener => listener())
    throw await toApiError(response)
  }
  return response
}

async function toApiError(response: Response): Promise<ApiError> {
  const problem: unknown = await response.json().catch(() => null)
  if (problem && typeof problem === 'object' && 'code' in problem && typeof problem.code === 'string') {
    const errors = 'errors' in problem && Array.isArray(problem.errors) ? problem.errors as FieldViolation[] : []
    const requestId = 'requestId' in problem && typeof problem.requestId === 'string' ? problem.requestId : undefined
    return new ApiError(response.status, problem.code, errors, requestId)
  }
  return new ApiError(response.status, 'REQUEST_FAILED')
}

/** Petición JSON a la API, con el token de la sesión si la hay. Usa los tipos de api/generated para T. */
export async function apiFetch<T>(path: string, options: Options = {}): Promise<T> {
  const response = await send(path, options, 'application/json')
  if (response.status === 204) return undefined as T
  return await response.json() as T
}

/** Como apiFetch, con el código de estado: una subida con Idempotency-Key responde 201 (guardada) o 202 (pendiente). */
export async function apiFetchWithStatus<T>(path: string, options: Options = {}): Promise<{ status: number; body: T }> {
  const response = await send(path, options, 'application/json')
  return { status: response.status, body: await response.json() as T }
}

/**
 * Descarga un fichero con el token de la sesión, por ejemplo una foto de una incidencia: un <img src> no puede
 * mandar la cabecera Authorization. Para mostrarlo, URL.createObjectURL(blob), y revokeObjectURL al desmontar.
 */
export async function fetchBlob(path: string, signal?: AbortSignal): Promise<Blob> {
  const response = await send(path, { signal }, '*/*')
  return await response.blob()
}
