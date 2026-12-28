import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { messageForError } from '../../../lib/errors'
import { server, startApiServer } from '../../../test/server'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { auditErrors } from './auditMessages'
import { AuditState } from './AuditState'
import { useAuditItems } from './useAuditItems'

startApiServer()

const EVENTS = '/audit/api/v1/audit-events'

/** Lo mínimo que una pantalla hace con el hook. */
function Events({ path = EVENTS }: { path?: string }) {
  const { items, error, retry, hasMore, loadMore, loadingMore, moreError } = useAuditItems<{ name: string }>(path)
  return (
    <>
      <AuditState items={items} error={error} empty="No hay eventos." onRetry={retry} />
      <ul>{items?.map(item => <li key={item.name}>{item.name}</li>)}</ul>
      {moreError ? <Alert message={messageForError(moreError, auditErrors)} /> : null}
      {hasMore && <Button loading={loadingMore} onClick={() => void loadMore()}>Cargar más</Button>}
    </>
  )
}

const pageOf = (names: string[], nextPageToken?: string) =>
  HttpResponse.json({ items: names.map(name => ({ name })), nextPageToken })

/** Responde a cada petición con lo que dé answer, a partir de su dirección. */
function answerWith(answer: (url: URL) => Response | Promise<Response>) {
  server.use(http.get(`*${EVENTS}`, ({ request }) => answer(new URL(request.url))))
}

/** Una respuesta que no sale hasta que el test llama a release. */
function held(response: () => Response) {
  let release = () => {}
  const gate = new Promise<void>(done => { release = done })
  return { release, answer: () => gate.then(response) }
}

const names = () => screen.queryAllByRole('listitem').map(item => item.textContent)
const settle = () => new Promise(done => setTimeout(done, 50))

describe('useAuditItems', () => {
  it('muestra "Cargando…" y después los datos', async () => {
    answerWith(() => pageOf(['uno']))
    render(<Events />)

    expect(screen.getByRole('status')).toHaveTextContent('Cargando…')
    expect(await screen.findByText('uno')).toBeInTheDocument()
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('con una respuesta vacía dice que no hay datos, sin error', async () => {
    answerWith(() => pageOf([]))
    render(<Events />)

    expect(await screen.findByText('No hay eventos.')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it.each([
    ['un error con code', () => HttpResponse.json({ code: 'INTERNAL_ERROR' }, { status: 500 }), 'Ha fallado algo en el servidor.'],
    ['el servicio caído', () => new HttpResponse(null, { status: 502 }), 'El servicio de auditoría no responde.'],
    ['un identificador mal escrito', () => HttpResponse.json({ code: 'MALFORMED_REQUEST' }, { status: 400 }), 'No se ha podido leer la búsqueda. Revisa el UUID.'],
  ])('con %s muestra su texto', async (_case, response, text) => {
    answerWith(response)
    render(<Events />)

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeInTheDocument()
  })

  it('"Reintentar" repite la petición y muestra los datos', async () => {
    let requests = 0
    answerWith(() => requests++ === 0 ? new HttpResponse(null, { status: 502 }) : pageOf(['uno']))
    render(<Events />)

    await userEvent.click(await screen.findByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByText('uno')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(requests).toBe(2)
  })

  it('"Cargar más" añade la página siguiente y desaparece en la última', async () => {
    const queries: string[] = []
    answerWith(url => {
      queries.push(url.search)
      return url.searchParams.has('pageToken') ? pageOf(['dos']) : pageOf(['uno'], 'a+b/c=')
    })
    render(<Events path={`${EVENTS}?type=X`} />)

    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más' }))

    expect(await screen.findByText('dos')).toBeInTheDocument()
    expect(names()).toEqual(['uno', 'dos'])
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
    expect(queries).toEqual(['?type=X', '?type=X&pageToken=a%2Bb%2Fc%3D'])
  })

  it('una página que falla conserva lo cargado y se puede repetir', async () => {
    let failed = false
    answerWith(url => {
      if (!url.searchParams.has('pageToken')) return pageOf(['uno'], 't1')
      if (failed) return pageOf(['dos'])
      failed = true
      return new HttpResponse(null, { status: 502 })
    })
    render(<Events />)

    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('El servicio de auditoría no responde.')
    expect(names()).toEqual(['uno'])

    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }))
    expect(await screen.findByText('dos')).toBeInTheDocument()
    expect(names()).toEqual(['uno', 'dos'])
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('descarta la respuesta tardía de otra dirección', async () => {
    const old = held(() => pageOf(['antigua']))
    answerWith(url => url.searchParams.has('type') ? pageOf(['nueva']) : old.answer())
    const { rerender } = render(<Events />)

    rerender(<Events path={`${EVENTS}?type=X`} />)
    expect(await screen.findByText('nueva')).toBeInTheDocument()

    old.release()
    await settle()
    expect(names()).toEqual(['nueva'])
  })

  it('descarta la página de "Cargar más" que llega después de cambiar de dirección', async () => {
    const old = held(() => pageOf(['antigua 2'], 't2'))
    answerWith(url => {
      if (url.searchParams.has('type')) return pageOf(['nueva'])
      return url.searchParams.has('pageToken') ? old.answer() : pageOf(['antigua 1'], 't1')
    })
    const { rerender } = render(<Events />)
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más' }))

    rerender(<Events path={`${EVENTS}?type=X`} />)
    expect(await screen.findByText('nueva')).toBeInTheDocument()

    old.release()
    await settle()
    expect(names()).toEqual(['nueva'])
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })
})
