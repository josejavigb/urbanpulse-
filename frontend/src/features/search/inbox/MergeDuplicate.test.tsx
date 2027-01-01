import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import type { Role } from '../../../lib/labels'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import type { DuplicateCandidate, InboxIncident } from './inboxApi'

startApiServer()

const incident = (id: number, title: string): InboxIncident => ({
  id, title, status: 'REPORTED', categoryId: 2, priority: null,
  createdAt: '2026-11-01T10:00:00Z', updatedAt: '2026-11-02T10:00:00Z', reportCount: 1,
})
const CARD = incident(102, 'No funciona la farola')
const RELATED = incident(101, 'Farola apagada')
const OTHER = incident(103, 'Bache en Alameda')

const candidate: DuplicateCandidate = {
  id: 'candidate-1', originalIncidentId: 101, duplicateIncidentId: 102, similarityScore: 0.92, status: 'PENDING',
  createdAt: '2026-11-01T10:00:00Z',
}

const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })

let inboxRequests: URL[]
let candidateRequests: number

/** La bandeja en dos páginas (la segunda, con la 103) y el candidato de la tarjeta 102, que deja de estar al unirlo. */
beforeEach(() => {
  inboxRequests = []
  candidateRequests = 0
  let merged = false
  server.use(
    http.get('*/api/v1/categories', () => HttpResponse.json([])),
    http.get('*/api/v1/departments', () => HttpResponse.json([])),
    http.get('*/api/v1/search/districts', () => HttpResponse.json([])),
    http.get('*/api/v1/search/incidents', ({ request }) => {
      const url = new URL(request.url)
      inboxRequests.push(url)
      return HttpResponse.json(url.searchParams.has('pageToken')
        ? { items: [OTHER] } : { items: [CARD, RELATED], nextPageToken: 'siguiente' })
    }),
    http.get('*/api/v1/search/duplicate-candidates/102', () => {
      candidateRequests += 1
      return HttpResponse.json({ items: merged ? [] : [candidate] })
    }),
    http.get('*/api/v1/incidents/:id', ({ params }) =>
      HttpResponse.json([CARD, RELATED].find(item => item.id === Number(params.id)))),
    http.post('*/api/v1/search/duplicates/candidate-1\\:merge', async ({ request }) => {
      const { survivorIncidentId } = await request.json() as { survivorIncidentId: number }
      merged = true
      return HttpResponse.json({
        survivorIncidentId, absorbedIncidentId: survivorIncidentId === 101 ? 102 : 101, reportCount: 2,
      })
    }),
  )
})

const list = () => screen.getByRole('list', { name: 'Incidencias' })
const cardOf = (title: string) =>
  within(list()).queryByRole('heading', { name: title })?.closest('li') ?? null

async function openCandidates(path = '/inbox', role: Role = 'OPERATOR') {
  renderApp(path, role)
  await userEvent.click(await screen.findByRole('button', { name: 'Ver posibles duplicados de la incidencia 102' }))
}

async function merge(survivorId: number) {
  await userEvent.click(await screen.findByRole('button', { name: 'Unir con la incidencia 101' }))
  await userEvent.click(await screen.findByRole('radio', { name: new RegExp(`^${survivorId} ·`) }))
  await userEvent.click(screen.getByRole('button', { name: 'Unir' }))
}

describe('Unir desde la bandeja (spec frontend/023)', () => {
  it('criterio 18: si se queda la relacionada, desaparece la tarjeta desde la que se unió y el mensaje sigue', async () => {
    await openCandidates()
    await merge(101)

    const message = await screen.findByText('Incidencias unidas.')
    expect(screen.getByRole('link', { name: 'Abrir la incidencia 101' })).toHaveAttribute('href', '/incidents/101')
    await waitFor(() => expect(message.closest('[aria-live="polite"]')).toHaveFocus())
    expect(cardOf('No funciona la farola')).toBeNull()
    expect(cardOf('Farola apagada')).not.toBeNull()
    expect(inboxRequests).toHaveLength(1)
  })

  it('criterios 18 y 27: si se queda la de la tarjeta, sigue con sus candidatos pedidos de nuevo y dos reportes', async () => {
    await openCandidates()
    expect(cardOf('No funciona la farola')).toHaveTextContent('· 1 reporte')
    await merge(102)

    expect(await screen.findByText('No hay candidatos pendientes para esta incidencia.')).toBeInTheDocument()
    expect(candidateRequests).toBe(2)
    expect(cardOf('No funciona la farola')).toHaveTextContent('· 2 reportes')
    expect(cardOf('Farola apagada')).toBeNull()
    expect(inboxRequests).toHaveLength(1)
  })

  it('criterio 27: si se queda la relacionada, que está en la lista, toma el número de la unión', async () => {
    await openCandidates()
    expect(cardOf('Farola apagada')).toHaveTextContent('· 1 reporte')
    await merge(101)

    await screen.findByText('Incidencias unidas.')
    expect(cardOf('Farola apagada')).toHaveTextContent('· 2 reportes')
    expect(inboxRequests).toHaveLength(1)
  })

  it('criterio 18: conserva los filtros y las páginas cargadas, y el mensaje se va al cambiar de filtro', async () => {
    await openCandidates('/inbox?priority=HIGH')
    await userEvent.click(screen.getByRole('button', { name: 'Cargar más incidencias' }))
    await within(list()).findByRole('heading', { name: 'Bache en Alameda' })
    await merge(101)

    await screen.findByText('Incidencias unidas.')
    expect(cardOf('Bache en Alameda')).not.toBeNull()
    expect(screen.getByRole('button', { name: 'Quitar filtro Prioridad: Alta' })).toBeInTheDocument()
    expect(inboxRequests).toHaveLength(2)

    await userEvent.click(screen.getByRole('button', { name: 'Quitar filtro Prioridad: Alta' }))
    expect(screen.queryByText('Incidencias unidas.')).not.toBeInTheDocument()
  })

  it('criterios 17 y 22: con el formulario abierto no se decide; un candidato confirmado todavía ofrece «Unir»', async () => {
    server.use(http.post('*/api/v1/search/duplicates/candidate-1\\:confirm', () =>
      HttpResponse.json({ ...candidate, status: 'CONFIRMED' })))
    await openCandidates()

    await userEvent.click(await screen.findByRole('button', { name: 'Unir con la incidencia 101' }))
    expect(screen.getByRole('button', { name: 'Confirmar candidato #101' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Rechazar candidato #101' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
    expect(screen.queryByRole('form', { name: 'Unir incidencias' })).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Confirmar candidato #101' }))
    expect(await screen.findByText('Duplicado confirmado')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Unir con la incidencia 101' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: 'Confirmar candidato #101' })).not.toBeInTheDocument()
  })

  it('criterio 22: un candidato rechazado ya no ofrece «Unir»', async () => {
    server.use(http.post('*/api/v1/search/duplicates/candidate-1\\:reject', () =>
      HttpResponse.json({ ...candidate, status: 'REJECTED' })))
    await openCandidates()

    await userEvent.click(await screen.findByRole('button', { name: 'Rechazar candidato #101' }))

    expect(await screen.findByText('Candidato rechazado')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Unir con la incidencia 101' })).not.toBeInTheDocument()
  })

  it('criterio 20: «Volver a cargar los candidatos» los pide otra vez y cierra el formulario', async () => {
    server.use(http.post('*/api/v1/search/duplicates/candidate-1\\:merge', () =>
      problem(409, 'DUPLICATE_CANDIDATE_NOT_MERGEABLE')))
    await openCandidates()
    await merge(101)

    await userEvent.click(await screen.findByRole('button', { name: 'Volver a cargar los candidatos' }))

    await waitFor(() => expect(candidateRequests).toBe(2))
    expect(await screen.findByRole('button', { name: 'Unir con la incidencia 101' })).toBeEnabled()
    expect(screen.queryByRole('form', { name: 'Unir incidencias' })).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each(['al abrir', 'al enviar'])('criterios 20 y 21: si una ya no existe %s, al recargar no queda candidato', async when => {
    // La otra unión ya la cerró: la segunda vez la lista viene vacía
    server.use(
      http.get('*/api/v1/search/duplicate-candidates/102', () => {
        candidateRequests += 1
        return HttpResponse.json({ items: candidateRequests === 1 ? [candidate] : [] })
      }),
      when === 'al abrir'
        ? http.get('*/api/v1/incidents/101', () => problem(404, 'INCIDENT_NOT_FOUND'))
        : http.post('*/api/v1/search/duplicates/candidate-1\\:merge', () => problem(404, 'INCIDENT_NOT_FOUND')),
    )
    await openCandidates()
    if (when === 'al abrir') await userEvent.click(await screen.findByRole('button', { name: 'Unir con la incidencia 101' }))
    else await merge(101)

    await userEvent.click(await screen.findByRole('button', { name: 'Volver a cargar los candidatos' }))

    expect(await screen.findByText('No hay candidatos pendientes para esta incidencia.')).toBeInTheDocument()
    expect(candidateRequests).toBe(2)
    expect(screen.queryByRole('form', { name: 'Unir incidencias' })).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('criterio 24: mientras se envía no se puede ocultar el panel y así volver a enviar', async () => {
    let release: () => void = () => {}
    const pending = new Promise<void>(resolve => { release = resolve })
    server.use(http.post('*/api/v1/search/duplicates/candidate-1\\:merge', async () => {
      await pending
      return problem(409, 'INCIDENT_LOCKED')
    }))
    await openCandidates()
    await merge(101)

    const toggle = screen.getByRole('button', { name: 'Ocultar posibles duplicados de la incidencia 102' })
    await waitFor(() => expect(toggle).toBeDisabled())
    release()
    await waitFor(() => expect(toggle).toBeEnabled())
    expect(screen.getByRole('alert')).toHaveTextContent('Otra persona ha cambiado la incidencia')
  })

  it.each<Role>(['TECHNICIAN', 'ADMIN'])('criterio 23: %s no ve los candidatos ni «Unir»', async role => {
    renderApp('/inbox', role)

    await screen.findByRole('heading', { name: 'No funciona la farola' })
    expect(screen.queryByRole('button', { name: /posibles duplicados|Unir/ })).not.toBeInTheDocument()
  })
})
