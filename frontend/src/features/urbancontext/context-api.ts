import type { components } from './generated/api'
import type { ContextViewModel, Selection } from './model'

type Snapshot = components['schemas']['UrbanContextResponse']
type SelectRequest = components['schemas']['SelectUrbanAssetRequest']
export class ContextApiError extends Error {
  readonly code: string
  readonly status: number
  constructor(code: string, status: number) { super(code); this.code = code; this.status = status }
}
function view(data: Snapshot): ContextViewModel {
  return { ...data, selectedAsset: data.selectedAsset ?? null,
    sources: data.sources.map(source => ({ ...source, observedAt: source.observedAt ?? null,
      ingestedAt: source.ingestedAt ?? null, expiresAt: source.expiresAt ?? null, code: source.code ?? null })) }
}
async function request(incidentId: number, token: string, selection?: SelectRequest, signal?: AbortSignal): Promise<ContextViewModel> {
  if (!Number.isSafeInteger(incidentId) || incidentId <= 0) throw new ContextApiError('VALIDATION_ERROR', 422)
  if (!token.trim()) throw new ContextApiError('UNAUTHENTICATED', 401)
  const response = await fetch(new URL(`/api/v1/incidents/${incidentId}/urban-context${selection ? ':select-asset' : ''}`, window.location.origin), {
    method: selection ? 'POST' : 'GET', cache: 'no-store', signal,
    headers: { Authorization: `Bearer ${token}`, Accept: 'application/json', ...(selection ? { 'Content-Type': 'application/json' } : {}) },
    body: selection ? JSON.stringify(selection) : undefined,
  })
  if (!response.ok) {
    const problem: unknown = await response.json().catch(() => null)
    const code = problem && typeof problem === 'object' && 'code' in problem && typeof problem.code === 'string' ? problem.code
      : response.status === 401 ? 'UNAUTHENTICATED' : response.status === 403 ? 'FORBIDDEN' : 'REQUEST_FAILED'
    throw new ContextApiError(code, response.status)
  }
  return view(await response.json() as Snapshot)
}
export const contextApi = {
  async find(incidentId: number, token: string, signal?: AbortSignal) {
    try { return await request(incidentId, token, undefined, signal) }
    catch (error) {
      if (error instanceof ContextApiError && error.status === 404 && error.code === 'URBAN_CONTEXT_NOT_FOUND') return null
      throw error
    }
  },
  select(incidentId: number, token: string, selection: Selection) { return request(incidentId, token, selection) },
}
