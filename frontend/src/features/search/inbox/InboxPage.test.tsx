import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import type { Role } from '../../../lib/labels'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import type { InboxIncident } from './inboxApi'

startApiServer()

const INCIDENT: InboxIncident = {
  id: 42,
  title: 'Farola apagada en Larios',
  status: 'ASSIGNED',
  categoryId: 2,
  priority: 'HIGH',
  createdAt: '2026-11-01T10:00:00Z',
  updatedAt: '2026-11-02T10:00:00Z',
}

const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })

function optionsRespond() {
  server.use(
    http.get('*/api/v1/categories', () => HttpResponse.json([
      { id: 2, name: 'Alumbrado público', active: true, departmentId: 4 },
    ])),
    http.get('*/api/v1/departments', () => HttpResponse.json([
      { id: 4, name: 'Alumbrado', active: true },
    ])),
    http.get('*/api/v1/search/districts', () => HttpResponse.json([
      { externalId: 'district-7', name: 'Centro' },
    ])),
  )
}

type Reply = (token: string | null, request: Request) => Response | Promise<Response>

function inboxRespond(reply: Reply) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/api/v1/search/incidents', ({ request }) => {
    const url = new URL(request.url)
    requests.push(url.searchParams)
    return reply(url.searchParams.get('pageToken'), request)
  }))
  return requests
}

describe('InboxPage (spec search/007)', () => {
  it.each<Role>(['OPERATOR', 'TECHNICIAN', 'ADMIN'])(
    'el personal con rol %s consulta la bandeja con filtros iniciales del backend',
    async role => {
      optionsRespond()
      const requests = inboxRespond(() => HttpResponse.json({ items: [INCIDENT], nextPageToken: null }))
      renderApp('/inbox', role)

      expect(await screen.findByRole('link', { name: /Farola apagada en Larios/ })).toBeInTheDocument()
      await waitFor(() => expect(requests).toHaveLength(1))
      expect(requests[0].get('pageSize')).toBe('20')
      expect(requests[0].has('statuses')).toBe(false)
      expect(within(screen.getByRole('list', { name: 'Incidencias' })).getByText('Asignada')).toBeInTheDocument()
      expect(within(screen.getByRole('list', { name: 'Incidencias' })).getByText('Alta')).toBeInTheDocument()
      expect(screen.getByText(/Alumbrado público · Creada/)).toBeInTheDocument()
    },
  )

  it.each<[Role, string]>([
    ['OPERATOR', 'Si no marcas ninguno, ves las reportadas y las validadas.'],
    ['TECHNICIAN', 'Si no marcas ninguno, ves las asignadas.'],
    ['ADMIN', 'Si no marcas ninguno, ves todos los estados.'],
  ])('explica qué estados ve %s si no marca ninguno', async (role, hint) => {
    optionsRespond()
    inboxRespond(() => HttpResponse.json({ items: [], nextPageToken: null }))
    renderApp('/inbox', role)

    expect(await screen.findByText(hint)).toBeInTheDocument()
  })

  it('aplica los filtros seleccionados en la consulta del inbox', async () => {
    optionsRespond()
    const requests = inboxRespond(() => HttpResponse.json({ items: [], nextPageToken: null }))
    renderApp('/inbox', 'OPERATOR')
    await screen.findByRole('option', { name: 'Alumbrado público' })
    const user = userEvent.setup()

    await user.click(screen.getByLabelText('Validada'))
    await user.selectOptions(screen.getByLabelText('Categoría'), '2')
    fireEvent.change(screen.getByLabelText('Creada desde'), { target: { value: '2026-03-29' } })
    fireEvent.change(screen.getByLabelText('Creada hasta'), { target: { value: '2026-03-30' } })
    await user.selectOptions(screen.getByLabelText('Prioridad'), 'HIGH')
    await user.selectOptions(screen.getByLabelText('Distrito'), 'district-7')
    await user.selectOptions(screen.getByLabelText('Departamento'), '4')
    await user.click(screen.getByRole('button', { name: 'Aplicar filtros' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    const params = requests[1]
    expect(params.getAll('statuses')).toEqual(['VALIDATED'])
    expect(params.get('categoryId')).toBe('2')
    expect(params.get('createdFrom')).toBe('2026-03-29')
    expect(params.get('createdTo')).toBe('2026-03-30')
    expect(params.get('priority')).toBe('HIGH')
    expect(params.get('districtId')).toBe('district-7')
    expect(params.get('departmentId')).toBe('4')
  })

  it('permite continuar desde una página vacía que tiene cursor', async () => {
    optionsRespond()
    const requests = inboxRespond(token => token
      ? HttpResponse.json({ items: [INCIDENT], nextPageToken: null })
      : HttpResponse.json({ items: [], nextPageToken: 'cursor-1' }))
    renderApp('/inbox', 'TECHNICIAN')

    expect(await screen.findByText('Esta página no contiene coincidencias. Puedes continuar la búsqueda.'))
      .toBeInTheDocument()
    await userEvent.setup().click(screen.getByRole('button', { name: 'Cargar más incidencias' }))

    expect(await screen.findByRole('link', { name: /Farola apagada en Larios/ })).toBeInTheDocument()
    expect(requests.map(params => params.get('pageToken'))).toEqual([null, 'cursor-1'])
    expect(screen.queryByRole('button', { name: 'Cargar más incidencias' })).not.toBeInTheDocument()
  })

  it('muestra el estado vacío cuando no hay coincidencias ni continuación', async () => {
    optionsRespond()
    inboxRespond(() => HttpResponse.json({ items: [], nextPageToken: null }))
    renderApp('/inbox', 'ADMIN')

    expect(await screen.findByText('No se han encontrado incidencias con estos filtros.')).toBeInTheDocument()
  })

  it('muestra errores y permite reintentar la búsqueda', async () => {
    optionsRespond()
    let calls = 0
    inboxRespond(() => {
      calls += 1
      return calls === 1
        ? problem(500, 'INTERNAL_ERROR')
        : HttpResponse.json({ items: [INCIDENT], nextPageToken: null })
    })
    renderApp('/inbox', 'OPERATOR')

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar búsqueda' }))

    expect(await screen.findByRole('link', { name: /Farola apagada en Larios/ })).toBeInTheDocument()
    expect(calls).toBe(2)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('limpiar filtros vuelve a los valores iniciales del rol', async () => {
    optionsRespond()
    const requests = inboxRespond(() => HttpResponse.json({ items: [], nextPageToken: null }))
    renderApp('/inbox', 'OPERATOR')
    await screen.findByRole('button', { name: 'Aplicar filtros' })
    const user = userEvent.setup()

    await user.click(screen.getByLabelText('Rechazada'))
    await user.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
    await waitFor(() => expect(requests).toHaveLength(2))
    await user.click(screen.getByRole('button', { name: 'Limpiar' }))

    await waitFor(() => expect(requests).toHaveLength(3))
    expect(requests[2].has('statuses')).toBe(false)
  })

  it('muestra el estado de carga de la búsqueda', async () => {
    optionsRespond()
    inboxRespond(() => new Promise(() => {}))
    renderApp('/inbox', 'TECHNICIAN')

    expect(await screen.findByText('Cargando incidencias…')).toBeInTheDocument()
  })
})
