const user = {
  id: 1, role: 'CITIZEN', fullName: 'Ciudadana de prueba',
  email: 'ciudadana@example.invalid', createdAt: '2026-01-01T10:00:00Z',
}
export const previewToken = 'citizen-preview-only'
const categories = [{ id: 7, name: 'Alumbrado', active: true }, { id: 8, name: 'Limpieza', active: true }]
const page = items => Response.json({ items, nextPageToken: null })
const problem = (status, code) => Response.json({ status, code, requestId: 'vista-previa' }, { status })

export function createCitizenScenario(scenario) {
  let offline = scenario === 'network'
  let nextId = 1
  let nextAttachmentId = 1
  const reports = new Map()
  const attachments = new Map()
  const rejectedOnce = new Set()

  function createReport(input) {
    const now = new Date().toISOString()
    const report = { ...input, id: nextId++, reporterId: user.id, status: 'REPORTED',
      priority: null, createdAt: now, updatedAt: now }
    reports.set(report.id, report)
    return report
  }

  if (scenario !== 'empty') {
    createReport({ title: 'Farola apagada en el paseo del muelle', description: 'Punto de luz sin servicio.',
      categoryId: 7, latitude: 36.716, longitude: -4.414, locationSource: 'MANUAL' })
  }

  async function respond(request) {
    request.signal.throwIfAborted()
    const { pathname, searchParams } = new URL(request.url)
    const path = pathname.replace(/^\/api\/v1\//, '')
    const { method } = request
    if (request.headers.get('Authorization') !== 'Bearer ' + previewToken) return problem(401, 'UNAUTHENTICATED')
    if (method === 'GET' && path === 'users/me') return Response.json(user)
    if (method === 'GET' && path === 'notifications/unread-count') return Response.json({ unreadCount: 0 })
    if (method === 'GET' && path === 'categories') return Response.json(categories)
    if (method === 'GET' && path === 'incidents' && searchParams.get('reporter') === 'me') {
      if (offline) throw new TypeError('Red simulada sin conexión')
      const status = searchParams.get('status')
      const category = searchParams.get('categoryId')
      const rows = [...reports.values()].filter(row => (!status || row.status === status)
        && (!category || row.categoryId === Number(category)))
      const ascending = searchParams.get('sort') === 'createdAtAsc'
      rows.sort((a, b) => ascending ? a.id - b.id : b.id - a.id)
      const offset = Number(searchParams.get('pageToken') ?? 0)
      const size = Number(searchParams.get('pageSize') ?? 20)
      if (!Number.isSafeInteger(offset) || offset < 0 || !Number.isSafeInteger(size) || size < 1)
        return problem(400, 'INVALID_PAGE_TOKEN')
      return Response.json({ items: rows.slice(offset, offset + size),
        nextPageToken: offset + size < rows.length ? String(offset + size) : null })
    }
    if (method === 'POST' && path === 'incidents')
      return Response.json(createReport(await request.json()), { status: 201 })

    const content = /^attachments\/(\d+)\/content$/.exec(path)
    if (method === 'GET' && content) {
      const file = attachments.get(Number(content[1]))?.file
      return file ? new Response(file, { headers: { 'Content-Type': file.type } }) : problem(404, 'ATTACHMENT_NOT_FOUND')
    }
    const match = /^incidents\/(\d+)(?:\/(attachments|status-changes|comments))?$/.exec(path)
    if (!match) return problem(501, 'PREVIEW_UNSUPPORTED')
    const report = reports.get(Number(match[1]))
    if (!report) return problem(404, 'INCIDENT_NOT_FOUND')
    const resource = match[2]
    if (method === 'GET' && !resource) return Response.json(report)
    if (method === 'GET' && (resource === 'status-changes' || resource === 'comments')) return page([])
    const saved = [...attachments.values()].filter(entry => entry.meta.incidentId === report.id)
    if (resource === 'attachments' && method === 'GET') return page(saved.map(entry => entry.meta))
    if (resource === 'attachments' && method === 'POST') {
      const file = (await request.formData()).get('file')
      if (!(file instanceof Blob) || !file.size) return problem(422, 'VALIDATION_ERROR')
      if (scenario === 'upload' && saved.length === 1 && !rejectedOnce.has(report.id)) {
        rejectedOnce.add(report.id)
        return problem(503, 'SERVICE_UNAVAILABLE')
      }
      const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', await file.arrayBuffer()))
      const sha256 = Array.from(hash, byte => byte.toString(16).padStart(2, '0')).join('')
      const meta = { id: nextAttachmentId++, incidentId: report.id, uploaderId: user.id, sha256, contentType: file.type,
        sizeBytes: file.size, createdAt: new Date().toISOString() }
      attachments.set(meta.id, { meta, file })
      return Response.json(meta, { status: 201 })
    }
    return problem(501, 'PREVIEW_UNSUPPORTED')
  }

  return { respond, restoreNetwork: () => { offline = false } }
}
