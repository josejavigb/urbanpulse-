import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'

startApiServer()

type Category = { id: number; name: string; departmentId: number; active: boolean }
type Suggestion = { categoryId: number; priority: string; updatedBy: number; updatedAt: string }
type Failure = { status: number; code: string }

const FUGAS: Category = { id: 10, name: 'Fugas', departmentId: 1, active: true }
const FAROLAS: Category = { id: 11, name: 'Farolas', departmentId: 2, active: true }
const BACHES: Category = { id: 12, name: 'Baches', departmentId: 1, active: false }
const OBRAS: Category = { id: 13, name: 'Obras', departmentId: 1, active: false }
const suggestionOf = (categoryId: number, priority: string): Suggestion => ({ categoryId, priority, updatedBy: 4, updatedAt: '2026-12-06T10:00:00Z' })

/**
 * La API simulada con estado, como el backend (spec lifecycle/012): lo que se guarda sale en la siguiente lista.
 * failOn hace fallar una petición (GET de la lista, PUT o DELETE) con el ProblemDetail que se pida.
 */
function suggestionsApi(categories: Category[], suggestions: Suggestion[], failOn: { list?: Failure; put?: Failure; delete?: Failure } = {}) {
  const state = { categories: structuredClone(categories), suggestions: structuredClone(suggestions) }
  const requests: { method: string; path: string; body?: unknown }[] = []
  const problem = ({ status, code }: Failure) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })
  server.use(
    http.get('*/api/v1/categories', ({ request }) => {
      requests.push({ method: 'GET', path: `/categories${new URL(request.url).search}` })
      return HttpResponse.json(state.categories)
    }),
    http.get('*/api/v1/priority-suggestions', () => {
      requests.push({ method: 'GET', path: '/priority-suggestions' })
      return failOn.list ? problem(failOn.list) : HttpResponse.json([...state.suggestions].sort((a, b) => a.categoryId - b.categoryId))
    }),
    http.put('*/api/v1/priority-suggestions/:id', async ({ params, request }) => {
      const id = Number(params.id)
      const body = await request.json() as { priority: string }
      requests.push({ method: 'PUT', path: `/priority-suggestions/${id}`, body })
      if (failOn.put) {
        // Como el backend: la categoría se ha dado de baja mientras tanto
        if (failOn.put.code === 'INVALID_CATEGORY') state.categories = state.categories.map(category => category.id === id ? { ...category, active: false } : category)
        return problem(failOn.put)
      }
      const saved = suggestionOf(id, body.priority)
      const existed = state.suggestions.some(suggestion => suggestion.categoryId === id)
      state.suggestions = [...state.suggestions.filter(suggestion => suggestion.categoryId !== id), saved]
      return HttpResponse.json(saved, { status: existed ? 200 : 201 })
    }),
    http.delete('*/api/v1/priority-suggestions/:id', ({ params }) => {
      const id = Number(params.id)
      requests.push({ method: 'DELETE', path: `/priority-suggestions/${id}` })
      if (failOn.delete) {
        // Como el backend: otro administrador ya la ha quitado
        if (failOn.delete.code === 'PRIORITY_SUGGESTION_NOT_FOUND') state.suggestions = state.suggestions.filter(suggestion => suggestion.categoryId !== id)
        return problem(failOn.delete)
      }
      state.suggestions = state.suggestions.filter(suggestion => suggestion.categoryId !== id)
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return requests
}

const rows = () => within(screen.getByRole('list', { name: 'Categorías' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.querySelector('strong')?.textContent === name)!
const names = () => rows().map(row => row.querySelector('strong')?.textContent)

async function open() {
  renderApp('/admin/priority-suggestions', 'ADMIN')
  await screen.findByRole('list', { name: 'Categorías' })
}

describe('Prioridad sugerida (spec lifecycle/012)', () => {
  it('lista las activas con su sugerencia o "Sin sugerencia", y la inactiva con sugerencia solo para quitarla (criterio 24)', async () => {
    const requests = suggestionsApi([FUGAS, FAROLAS, BACHES, OBRAS], [suggestionOf(10, 'HIGH'), suggestionOf(12, 'LOW')])
    await open()

    expect(requests).toEqual(expect.arrayContaining([{ method: 'GET', path: '/categories?includeInactive=true' }]))
    // Obras está inactiva y sin sugerencia: no sale
    expect(names()).toEqual(['Fugas', 'Farolas', 'Baches'])
    expect(within(rowOf('Fugas')).getByText('Sugerida: Alta')).toBeInTheDocument()
    expect(within(rowOf('Farolas')).getByText('Sin sugerencia')).toBeInTheDocument()
    expect(within(rowOf('Baches')).getByText('Sugerida: Baja')).toBeInTheDocument()
    expect(within(rowOf('Baches')).getByText('Inactiva')).toBeInTheDocument()
    expect(within(rowOf('Baches')).getAllByRole('button').map(button => button.textContent)).toEqual(['Quitar'])
    expect(within(rowOf('Baches')).queryByRole('combobox')).not.toBeInTheDocument()
    expect(within(rowOf('Fugas')).queryByText('Inactiva')).not.toBeInTheDocument()
  })

  it('fija la de una categoría sin sugerencia con PUT y avisa (criterio 25)', async () => {
    const requests = suggestionsApi([FAROLAS], [])
    await open()
    const user = userEvent.setup()

    await user.selectOptions(within(rowOf('Farolas')).getByLabelText('Prioridad sugerida para Farolas'), 'Urgente')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar la prioridad sugerida de Farolas' }))

    expect(await screen.findByText('«Farolas»: prioridad sugerida Urgente.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'PUT', path: '/priority-suggestions/11', body: { priority: 'URGENT' } })
    await waitFor(() => expect(within(rowOf('Farolas')).getByText('Sugerida: Urgente')).toBeInTheDocument())
  })

  it('cambia la de una categoría que ya tiene y la lista muestra la nueva (criterio 25)', async () => {
    const requests = suggestionsApi([FUGAS], [suggestionOf(10, 'MEDIUM')])
    await open()
    const user = userEvent.setup()

    expect(within(rowOf('Fugas')).getByLabelText('Prioridad sugerida para Fugas')).toHaveValue('MEDIUM')
    await user.selectOptions(within(rowOf('Fugas')).getByLabelText('Prioridad sugerida para Fugas'), 'Alta')
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Cambiar la prioridad sugerida de Fugas' }))

    await waitFor(() => expect(within(rowOf('Fugas')).getByText('Sugerida: Alta')).toBeInTheDocument())
    expect(requests).toContainEqual({ method: 'PUT', path: '/priority-suggestions/10', body: { priority: 'HIGH' } })
  })

  it('sin elegir prioridad no llama a la API', async () => {
    const requests = suggestionsApi([FAROLAS], [])
    await open()

    await userEvent.setup().click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar la prioridad sugerida de Farolas' }))

    expect(within(rowOf('Farolas')).getByText('Elige la prioridad.')).toBeInTheDocument()
    expect(requests.filter(request => request.method === 'PUT')).toHaveLength(0)
  })

  it('quita una sugerencia después de confirmarlo (criterio 26)', async () => {
    const requests = suggestionsApi([FUGAS], [suggestionOf(10, 'HIGH')])
    await open()
    const user = userEvent.setup()

    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Quitar la prioridad sugerida de Fugas' }))
    expect(requests.filter(request => request.method === 'DELETE')).toHaveLength(0)
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, quitar' }))

    await waitFor(() => expect(within(rowOf('Fugas')).getByText('Sin sugerencia')).toBeInTheDocument())
    expect(requests).toContainEqual({ method: 'DELETE', path: '/priority-suggestions/10' })
  })

  it('un 422 INVALID_CATEGORY al fijar lo explica y vuelve a cargar la lista (criterio 27)', async () => {
    const requests = suggestionsApi([FUGAS, FAROLAS], [], { put: { status: 422, code: 'INVALID_CATEGORY' } })
    await open()
    const user = userEvent.setup()

    await user.selectOptions(within(rowOf('Farolas')).getByLabelText('Prioridad sugerida para Farolas'), 'Alta')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar la prioridad sugerida de Farolas' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('La categoría no existe o está dada de baja.')
    // Farolas ya está inactiva y sin sugerencia: desaparece al recargar, sin mostrar lo que no se guardó
    await waitFor(() => expect(names()).toEqual(['Fugas']))
    expect(requests.filter(request => request.path === '/priority-suggestions')).toHaveLength(2)
  })

  it('un 404 al quitar una que otro ya quitó lo explica y vuelve a cargar la lista (criterio 27)', async () => {
    const requests = suggestionsApi([FUGAS], [suggestionOf(10, 'HIGH')], { delete: { status: 404, code: 'PRIORITY_SUGGESTION_NOT_FOUND' } })
    await open()
    const user = userEvent.setup()

    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Quitar la prioridad sugerida de Fugas' }))
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, quitar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Esa categoría ya no tiene prioridad sugerida.')
    await waitFor(() => expect(within(rowOf('Fugas')).getByText('Sin sugerencia')).toBeInTheDocument())
    expect(requests.filter(request => request.path === '/priority-suggestions')).toHaveLength(2)
  })

  it('si falla la recarga después de guardar, no deja a la vista la lista anterior (criterio 27)', async () => {
    suggestionsApi([FUGAS, FAROLAS], [])
    await open()
    server.use(http.get('*/api/v1/priority-suggestions', () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })))
    const user = userEvent.setup()

    await user.selectOptions(within(rowOf('Farolas')).getByLabelText('Prioridad sugerida para Farolas'), 'Alta')
    await user.click(within(rowOf('Farolas')).getByRole('button', { name: 'Fijar la prioridad sugerida de Farolas' }))

    expect(await screen.findByRole('button', { name: 'Reintentar' })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Categorías' })).not.toBeInTheDocument()
  })

  it('un 403 al cargar dice que no tiene permiso (criterio 27)', async () => {
    suggestionsApi([FUGAS], [], { list: { status: 403, code: 'FORBIDDEN' } })
    renderApp('/admin/priority-suggestions', 'ADMIN')

    expect(await screen.findByRole('alert')).toHaveTextContent('No tienes permiso.')
    expect(screen.queryByRole('list', { name: 'Categorías' })).not.toBeInTheDocument()
  })

  it.each([
    ['fijar', 'put'],
    ['quitar', 'delete'],
  ] as const)('un 403 al %s dice que no tiene permiso y la lista no cambia (criterio 27)', async (_action, method) => {
    suggestionsApi([FUGAS], [suggestionOf(10, 'MEDIUM')], { [method]: { status: 403, code: 'FORBIDDEN' } })
    await open()
    const user = userEvent.setup()

    if (method === 'put') {
      await user.selectOptions(within(rowOf('Fugas')).getByLabelText('Prioridad sugerida para Fugas'), 'Alta')
      await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Cambiar la prioridad sugerida de Fugas' }))
    } else {
      await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Quitar la prioridad sugerida de Fugas' }))
      await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, quitar' }))
    }

    expect(await screen.findByRole('alert')).toHaveTextContent('No tienes permiso.')
    expect(within(rowOf('Fugas')).getByText('Sugerida: Media')).toBeInTheDocument()
  })
})
