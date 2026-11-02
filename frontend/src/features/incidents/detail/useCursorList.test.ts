import { act, renderHook, waitFor } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { useCursorList } from './useCursorList'

startApiServer()

// Responde a GET /incidents/42/comments y /incidents con las páginas dadas y anota la query de cada petición
function respond(route: string, pages: Array<{ items: Array<{ id: number }>; nextPageToken?: string }>): URLSearchParams[] {
  const queries: URLSearchParams[] = []
  server.use(http.get(route, ({ request }) => {
    const query = new URL(request.url).searchParams
    queries.push(query)
    return HttpResponse.json(pages[queries.length - 1] ?? { items: [] })
  }))
  return queries
}

describe('useCursorList (spec frontend/005)', () => {
  it('sin tamaño de página pide 6 y no manda pageToken, como hasta ahora el detalle', async () => {
    const queries = respond('*/api/v1/incidents/42/comments', [{ items: [{ id: 1 }] }])
    const { result } = renderHook(() => useCursorList<{ id: number }>('/api/v1/incidents/42/comments'))

    await waitFor(() => expect(result.current.items).toEqual([{ id: 1 }]))
    expect(queries).toHaveLength(1)
    expect(queries[0].get('pageSize')).toBe('6')
    expect(queries[0].has('pageToken')).toBe(false)
  })

  it('con un tamaño de página propio lo manda en pageSize', async () => {
    const queries = respond('*/api/v1/incidents/42/comments', [{ items: [{ id: 1 }] }])
    const { result } = renderHook(() => useCursorList<{ id: number }>('/api/v1/incidents/42/comments', 20))

    await waitFor(() => expect(result.current.items).toEqual([{ id: 1 }]))
    expect(queries[0].get('pageSize')).toBe('20')
  })

  it('si la ruta ya trae query la conserva y añade pageSize y pageToken con &', async () => {
    const queries = respond('*/api/v1/incidents', [{ items: [{ id: 1 }], nextPageToken: 'c2' }, { items: [{ id: 2 }] }])
    const { result } = renderHook(() => useCursorList<{ id: number }>('/api/v1/incidents?reporter=me', 20))

    await waitFor(() => expect(result.current.items).toEqual([{ id: 1 }]))
    expect(queries[0].get('reporter')).toBe('me')
    expect(queries[0].get('pageSize')).toBe('20')
    expect(queries[0].has('pageToken')).toBe(false)

    act(() => result.current.more())

    await waitFor(() => expect(result.current.items).toEqual([{ id: 1 }, { id: 2 }]))
    expect(queries).toHaveLength(2)
    expect(queries[1].get('reporter')).toBe('me')
    expect(queries[1].get('pageSize')).toBe('20')
    expect(queries[1].get('pageToken')).toBe('c2')
  })
})
