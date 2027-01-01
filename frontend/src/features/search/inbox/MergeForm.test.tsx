import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderWithSession } from '../../../test/renderWithSession'
import { server, startApiServer } from '../../../test/server'
import { MergeForm } from './MergeForm'

startApiServer()

const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })
const incidents: Record<string, { id: number; title: string; status: string }> = {
  101: { id: 101, title: 'Farola apagada', status: 'ASSIGNED' },
  102: { id: 102, title: 'No funciona la farola', status: 'REPORTED' },
}
const onMerged = vi.fn()
const onCancel = vi.fn()
const onReload = vi.fn()

beforeEach(() => {
  vi.clearAllMocks()
  server.use(http.get('*/api/v1/incidents/:id', ({ params }) => HttpResponse.json(incidents[String(params.id)])))
})

/** Responde a :merge con la respuesta que toque y guarda las claves y los cuerpos recibidos. */
function mergeRespond(reply: () => Response | Promise<Response>) {
  const sent: { key: string | null; body: unknown }[] = []
  server.use(http.post('*/api/v1/search/duplicates/candidate-1\\:merge', async ({ request }) => {
    sent.push({ key: request.headers.get('Idempotency-Key'), body: await request.json() })
    return reply()
  }))
  return sent
}

const show = () => renderWithSession(<MergeForm candidateId="candidate-1" incidentId={102} relatedIncidentId={101}
  onMerged={onMerged} onCancel={onCancel} onReload={onReload} />, 'OPERATOR')

const submit = () => screen.getByRole('button', { name: 'Unir' })
const keep101 = () => screen.findByRole('radio', { name: /101 · Farola apagada/ })

describe('MergeForm (spec frontend/023, entrega 2)', () => {
  it('criterio 17: ofrece las dos con su estado, ninguna marcada, y sin elegir no llama', async () => {
    const sent = mergeRespond(() => HttpResponse.json({}))
    show()

    const first = await keep101()
    const second = screen.getByRole('radio', { name: /102 · No funciona la farola/ })
    expect(first).toHaveAccessibleName(/Asignada/)
    expect(second).toHaveAccessibleName(/Reportada/)
    expect(first).not.toBeChecked()
    expect(second).not.toBeChecked()
    await waitFor(() => expect(screen.getByRole('form', { name: 'Unir incidencias' })).toHaveFocus())

    await userEvent.click(submit())
    expect(screen.getByRole('alert')).toHaveTextContent('Elige qué incidencia se queda.')
    expect(sent).toHaveLength(0)
  })

  it('criterio 18: envía la elegida y entrega el resultado', async () => {
    const result = { survivorIncidentId: 101, absorbedIncidentId: 102, reportCount: 2 }
    const sent = mergeRespond(() => HttpResponse.json(result))
    show()

    await userEvent.click(await keep101())
    await userEvent.click(submit())

    await waitFor(() => expect(onMerged).toHaveBeenCalledExactlyOnceWith(result))
    expect(sent).toEqual([{ key: expect.stringMatching(/^[0-9a-f-]{36}$/), body: { survivorIncidentId: 101 } }])
  })

  it.each<[string, () => Response, string]>([
    ['un 500', () => problem(500, 'INTERNAL_ERROR'), 'Ha fallado algo en el servidor.'],
    ['un fallo de conexión', () => HttpResponse.error(), 'No hay conexión con el servidor.'],
  ])('criterio 21: con %s al leer una, no deja unir y permite reintentar', async (_name, reply, text) => {
    server.use(http.get('*/api/v1/incidents/101', reply, { once: true }))
    show()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByRole('button', { name: 'Volver a cargar los candidatos' })).not.toBeInTheDocument()
    expect(submit()).toBeDisabled()
    expect(screen.queryByRole('radio')).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }))
    expect(await keep101()).toBeInTheDocument()
    expect(submit()).toBeEnabled()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('criterio 21: si una de las dos ya no existe al abrir, ofrece volver a cargar en lugar de reintentar', async () => {
    server.use(http.get('*/api/v1/incidents/101', () => problem(404, 'INCIDENT_NOT_FOUND')))
    show()

    expect(await screen.findByRole('alert'))
      .toHaveTextContent('No encontramos la incidencia. Puede que se haya unido a otra.')
    expect(screen.queryByRole('button', { name: 'Reintentar' })).not.toBeInTheDocument()
    expect(submit()).toBeDisabled()

    await userEvent.click(screen.getByRole('button', { name: 'Volver a cargar los candidatos' }))
    expect(onReload).toHaveBeenCalledOnce()
  })

  it.each<[string, () => Response, string]>([
    ['INCIDENT_NOT_MERGEABLE', () => problem(409, 'INCIDENT_NOT_MERGEABLE'), 'No se pueden unir así. La que desaparece tiene que estar reportada o validada, y la que se queda no puede estar cerrada ni rechazada. Prueba a quedarte con la otra.'],
    ['INCIDENT_LOCKED', () => problem(409, 'INCIDENT_LOCKED'), 'No se puede hacer. Otra persona ha cambiado la incidencia mientras tanto. Recarga y vuelve a intentarlo.'],
    ['IDEMPOTENCY_KEY_REUSED', () => problem(409, 'IDEMPOTENCY_KEY_REUSED'), 'Ya se había hecho. El primer envío sí llegó, con otros datos. Actualiza para ver el resultado.'],
    ['IDEMPOTENCY_KEY_IN_PROGRESS', () => problem(409, 'IDEMPOTENCY_KEY_IN_PROGRESS'), 'El envío anterior sigue en curso. Espera unos segundos y vuelve a intentarlo.'],
    ['DUPLICATE_CANDIDATE_NOT_MERGEABLE', () => problem(409, 'DUPLICATE_CANDIDATE_NOT_MERGEABLE'), 'Este candidato ya no se puede unir: se rechazó, o una de las dos incidencias ya se ha unido. Vuelve a cargar los candidatos.'],
    ['INCIDENT_NOT_FOUND', () => problem(404, 'INCIDENT_NOT_FOUND'), 'No encontramos la incidencia. Puede que se haya unido a otra.'],
    ['DUPLICATE_CANDIDATE_NOT_FOUND', () => problem(404, 'DUPLICATE_CANDIDATE_NOT_FOUND'), 'No se ha podido completar. Vuelve a intentarlo.'],
    ['un fallo de conexión', () => HttpResponse.error(), 'No hay conexión con el servidor. Comprueba la conexión y vuelve a intentarlo.'],
  ])('criterio 20: con %s explica el motivo y conserva la elección', async (name, reply, text) => {
    mergeRespond(reply)
    show()

    await userEvent.click(await keep101())
    await userEvent.click(submit())

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(await keep101()).toBeChecked()
    expect(submit()).toBeEnabled()
    expect(onMerged).not.toHaveBeenCalled()
    expect(screen.queryAllByRole('button', { name: 'Volver a cargar los candidatos' }))
      .toHaveLength(['DUPLICATE_CANDIDATE_NOT_MERGEABLE', 'INCIDENT_NOT_FOUND'].includes(name) ? 1 : 0)
  })

  it('criterio 20: «Volver a cargar los candidatos» pide recargar', async () => {
    mergeRespond(() => problem(409, 'DUPLICATE_CANDIDATE_NOT_MERGEABLE'))
    show()

    await userEvent.click(await keep101())
    await userEvent.click(submit())
    await userEvent.click(await screen.findByRole('button', { name: 'Volver a cargar los candidatos' }))

    expect(onReload).toHaveBeenCalledOnce()
  })

  it('criterio 24: reintentar lleva la misma clave; cerrar y abrir, otra', async () => {
    const sent = mergeRespond(() => HttpResponse.error())
    const view = show()
    await userEvent.click(await keep101())
    await userEvent.click(submit())
    await screen.findByRole('alert')
    await userEvent.click(screen.getByRole('radio', { name: /102/ }))
    await userEvent.click(submit())
    await waitFor(() => expect(sent).toHaveLength(2))
    expect(sent[1].key).toBe(sent[0].key)

    await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
    expect(onCancel).toHaveBeenCalledOnce()
    view.unmount()
    show()
    await userEvent.click(await keep101())
    await userEvent.click(submit())
    await waitFor(() => expect(sent).toHaveLength(3))
    expect(sent[2].key).not.toBe(sent[0].key)
  })

  it('criterio 24: mientras se envía no se puede enviar otra vez ni cancelar', async () => {
    let release: () => void = () => {}
    const pending = new Promise<void>(resolve => { release = resolve })
    mergeRespond(async () => { await pending; return HttpResponse.json({ survivorIncidentId: 101 }) })
    show()

    await userEvent.click(await keep101())
    await userEvent.click(submit())

    expect(await screen.findByRole('button', { name: 'Enviando…' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Cancelar' })).toBeDisabled()
    release()
    await waitFor(() => expect(onMerged).toHaveBeenCalledOnce())
  })
})
