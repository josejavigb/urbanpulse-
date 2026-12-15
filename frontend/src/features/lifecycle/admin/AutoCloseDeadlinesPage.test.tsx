import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'

startApiServer()

type Category = { id: number; name: string; departmentId: number; active: boolean }
type Deadline = { categoryId: number; days: number; updatedBy: number; updatedAt: string }
type Failure = { status: number; code: string }

const FUGAS: Category = { id: 10, name: 'Fugas', departmentId: 1, active: true }
const FAROLAS: Category = { id: 11, name: 'Farolas', departmentId: 2, active: true }
const BACHES: Category = { id: 12, name: 'Baches', departmentId: 1, active: false }
const OBRAS: Category = { id: 13, name: 'Obras', departmentId: 1, active: false }
const deadlineOf = (categoryId: number, days: number): Deadline => ({ categoryId, days, updatedBy: 4, updatedAt: '2026-12-11T10:00:00Z' })

/**
 * La API simulada con estado, como el backend (spec lifecycle/017): lo que se guarda sale en la siguiente lista.
 * failOn hace fallar una petición (GET de la lista, PUT o DELETE) con el ProblemDetail que se pida.
 */
function deadlinesApi(categories: Category[], deadlines: Deadline[], failOn: { list?: Failure; put?: Failure; delete?: Failure } = {}) {
  const state = { categories: structuredClone(categories), deadlines: structuredClone(deadlines) }
  const requests: { method: string; path: string; body?: unknown }[] = []
  const problem = ({ status, code }: Failure) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })
  server.use(
    http.get('*/api/v1/categories', ({ request }) => {
      requests.push({ method: 'GET', path: `/categories${new URL(request.url).search}` })
      return HttpResponse.json(state.categories)
    }),
    http.get('*/api/v1/auto-close-deadlines', () => {
      requests.push({ method: 'GET', path: '/auto-close-deadlines' })
      return failOn.list
        ? problem(failOn.list)
        : HttpResponse.json({ defaultDays: 7, deadlines: [...state.deadlines].sort((a, b) => a.categoryId - b.categoryId) })
    }),
    http.put('*/api/v1/auto-close-deadlines/:id', async ({ params, request }) => {
      const id = Number(params.id)
      const body = await request.json() as { days: number }
      requests.push({ method: 'PUT', path: `/auto-close-deadlines/${id}`, body })
      if (failOn.put) {
        // Como el backend: la categoría se ha dado de baja mientras tanto
        if (failOn.put.code === 'INVALID_CATEGORY') state.categories = state.categories.map(category => category.id === id ? { ...category, active: false } : category)
        return problem(failOn.put)
      }
      const saved = deadlineOf(id, body.days)
      const existed = state.deadlines.some(deadline => deadline.categoryId === id)
      state.deadlines = [...state.deadlines.filter(deadline => deadline.categoryId !== id), saved]
      return HttpResponse.json(saved, { status: existed ? 200 : 201 })
    }),
    http.delete('*/api/v1/auto-close-deadlines/:id', ({ params }) => {
      const id = Number(params.id)
      requests.push({ method: 'DELETE', path: `/auto-close-deadlines/${id}` })
      if (failOn.delete) {
        // Como el backend: otro administrador ya lo ha quitado
        if (failOn.delete.code === 'AUTO_CLOSE_DEADLINE_NOT_FOUND') state.deadlines = state.deadlines.filter(deadline => deadline.categoryId !== id)
        return problem(failOn.delete)
      }
      state.deadlines = state.deadlines.filter(deadline => deadline.categoryId !== id)
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return requests
}

const rows = () => within(screen.getByRole('list', { name: 'Categorías' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.querySelector('strong')?.textContent === name)!
const names = () => rows().map(row => row.querySelector('strong')?.textContent)
const daysField = (name: string) => within(rowOf(name)).getByLabelText(`Plazo de cierre de ${name} (días)`)

async function open() {
  renderApp('/admin/auto-close-deadlines', 'ADMIN')
  await screen.findByRole('list', { name: 'Categorías' })
}

describe('Plazo de cierre (spec lifecycle/017)', () => {
  it('lista las activas con su plazo o el general, y la inactiva con plazo solo para quitarlo (criterio 24)', async () => {
    const requests = deadlinesApi([FUGAS, FAROLAS, BACHES, OBRAS], [deadlineOf(10, 15), deadlineOf(12, 30)])
    await open()

    expect(screen.getByRole('heading', { level: 1, name: 'Plazo de cierre' })).toBeInTheDocument()
    expect(requests).toEqual(expect.arrayContaining([{ method: 'GET', path: '/categories?includeInactive=true' }]))
    // Obras está inactiva y sin plazo: no sale
    expect(names()).toEqual(['Fugas', 'Farolas', 'Baches'])
    expect(within(rowOf('Fugas')).getByText('15 días')).toBeInTheDocument()
    expect(within(rowOf('Farolas')).getByText('Plazo general (7 días)')).toBeInTheDocument()
    expect(within(rowOf('Baches')).getByText('30 días')).toBeInTheDocument()
    expect(within(rowOf('Baches')).getByText('Inactiva')).toBeInTheDocument()
    expect(within(rowOf('Baches')).getAllByRole('button').map(button => button.textContent)).toEqual(['Quitar'])
    expect(within(rowOf('Baches')).queryByRole('textbox')).not.toBeInTheDocument()
    expect(within(rowOf('Fugas')).queryByText('Inactiva')).not.toBeInTheDocument()
  })

  it('fija el de una categoría sin plazo con PUT y avisa (criterio 25)', async () => {
    const requests = deadlinesApi([FAROLAS], [])
    await open()
    const user = userEvent.setup()

    await user.type(daysField('Farolas'), '15')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar el plazo de cierre de Farolas' }))

    expect(await screen.findByText('«Farolas»: plazo de cierre de 15 días.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'PUT', path: '/auto-close-deadlines/11', body: { days: 15 } })
    await waitFor(() => expect(within(rowOf('Farolas')).getByText('15 días')).toBeInTheDocument())
  })

  it('cambia el de una categoría que ya tiene y la lista muestra el nuevo (criterio 25)', async () => {
    const requests = deadlinesApi([FUGAS], [deadlineOf(10, 10)])
    await open()
    const user = userEvent.setup()

    expect(daysField('Fugas')).toHaveValue('10')
    await user.clear(daysField('Fugas'))
    await user.type(daysField('Fugas'), '20')
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Cambiar el plazo de cierre de Fugas' }))

    await waitFor(() => expect(within(rowOf('Fugas')).getByText('20 días')).toBeInTheDocument())
    expect(requests).toContainEqual({ method: 'PUT', path: '/auto-close-deadlines/10', body: { days: 20 } })
  })

  it.each(['', '2', '91', '15.5', 'quince', '1e1'])('con "%s" no llama a la API y explica el rango (criterio 26)', async value => {
    const requests = deadlinesApi([FAROLAS], [])
    await open()
    const user = userEvent.setup()

    if (value) await user.type(daysField('Farolas'), value)
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar el plazo de cierre de Farolas' }))

    expect(within(rowOf('Farolas')).getByText('Escribe un número de días entre 3 y 90.')).toBeInTheDocument()
    expect(requests.filter(request => request.method === 'PUT')).toHaveLength(0)
  })

  it('acepta los extremos 3 y 90 (criterio 26)', async () => {
    const requests = deadlinesApi([FUGAS, FAROLAS], [])
    await open()
    const user = userEvent.setup()

    await user.type(daysField('Fugas'), '3')
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Fijar el plazo de cierre de Fugas' }))
    await waitFor(() => expect(within(rowOf('Fugas')).getByText('3 días')).toBeInTheDocument())
    await user.type(daysField('Farolas'), '90')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar el plazo de cierre de Farolas' }))

    await waitFor(() => expect(within(rowOf('Farolas')).getByText('90 días')).toBeInTheDocument())
    expect(requests.filter(request => request.method === 'PUT').map(request => request.body)).toEqual([{ days: 3 }, { days: 90 }])
  })

  it('quita un plazo después de confirmarlo y vuelve al general (criterio 27)', async () => {
    const requests = deadlinesApi([FUGAS], [deadlineOf(10, 15)])
    await open()
    const user = userEvent.setup()

    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Quitar el plazo de cierre de Fugas' }))
    expect(requests.filter(request => request.method === 'DELETE')).toHaveLength(0)
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, quitar' }))

    await waitFor(() => expect(within(rowOf('Fugas')).getByText('Plazo general (7 días)')).toBeInTheDocument())
    expect(requests).toContainEqual({ method: 'DELETE', path: '/auto-close-deadlines/10' })
  })

  it('un 422 INVALID_CATEGORY al fijar lo explica y vuelve a cargar la lista (criterio 28)', async () => {
    const requests = deadlinesApi([FUGAS, FAROLAS], [], { put: { status: 422, code: 'INVALID_CATEGORY' } })
    await open()
    const user = userEvent.setup()

    await user.type(daysField('Farolas'), '15')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar el plazo de cierre de Farolas' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('La categoría no existe o está dada de baja.')
    // Farolas ya está inactiva y sin plazo: desaparece al recargar, sin mostrar lo que no se guardó
    await waitFor(() => expect(names()).toEqual(['Fugas']))
    expect(requests.filter(request => request.path === '/auto-close-deadlines')).toHaveLength(2)
  })

  it('un 404 al quitar uno que otro ya quitó lo explica y vuelve a cargar la lista (criterio 28)', async () => {
    const requests = deadlinesApi([FUGAS], [deadlineOf(10, 15)], { delete: { status: 404, code: 'AUTO_CLOSE_DEADLINE_NOT_FOUND' } })
    await open()
    const user = userEvent.setup()

    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Quitar el plazo de cierre de Fugas' }))
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, quitar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Esa categoría ya no tiene plazo de cierre propio.')
    await waitFor(() => expect(within(rowOf('Fugas')).getByText('Plazo general (7 días)')).toBeInTheDocument())
    expect(requests.filter(request => request.path === '/auto-close-deadlines')).toHaveLength(2)
  })

  it('si falla la recarga después de guardar, no deja a la vista la lista anterior (criterio 28)', async () => {
    deadlinesApi([FUGAS, FAROLAS], [])
    await open()
    server.use(http.get('*/api/v1/auto-close-deadlines', () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })))
    const user = userEvent.setup()

    await user.type(daysField('Farolas'), '15')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar el plazo de cierre de Farolas' }))

    expect(await screen.findByRole('button', { name: 'Reintentar' })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Categorías' })).not.toBeInTheDocument()
  })

  it('un 403 al cargar dice que no tiene permiso (criterio 28)', async () => {
    deadlinesApi([FUGAS], [], { list: { status: 403, code: 'FORBIDDEN' } })
    renderApp('/admin/auto-close-deadlines', 'ADMIN')

    expect(await screen.findByRole('alert')).toHaveTextContent('No tienes permiso.')
    expect(screen.queryByRole('list', { name: 'Categorías' })).not.toBeInTheDocument()
  })

  it.each([
    ['fijar', 'put'],
    ['quitar', 'delete'],
  ] as const)('un 403 al %s dice que no tiene permiso y la lista no cambia (criterio 28)', async (_action, method) => {
    deadlinesApi([FUGAS], [deadlineOf(10, 10)], { [method]: { status: 403, code: 'FORBIDDEN' } })
    await open()
    const user = userEvent.setup()

    if (method === 'put') {
      await user.clear(daysField('Fugas'))
      await user.type(daysField('Fugas'), '20')
      await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Cambiar el plazo de cierre de Fugas' }))
    } else {
      await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Quitar el plazo de cierre de Fugas' }))
      await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, quitar' }))
    }

    expect(await screen.findByRole('alert')).toHaveTextContent('No tienes permiso.')
    expect(within(rowOf('Fugas')).getByText('10 días')).toBeInTheDocument()
  })
})
