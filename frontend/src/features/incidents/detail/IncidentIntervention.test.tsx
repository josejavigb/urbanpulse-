import { render, screen, waitFor } from '@testing-library/react'
import { File as NodeFile } from 'node:buffer'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { resetUploadKeys } from './attachmentUpload'
import { IncidentIntervention as Intervention } from './IncidentIntervention'
import type { ComponentProps } from 'react'
import { useAvailableActions } from '../../lifecycle/useAvailableActions'
import { incident, problem, respondActions } from './testFixtures'
import type { Incident } from './detailApi'

startApiServer()
beforeEach(async () => {
  resetUploadKeys()
  const form = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
  vi.stubGlobal('FormData', form.constructor); vi.stubGlobal('File', NodeFile)
  respondActions(['RESOLVE'])
})
afterEach(() => vi.unstubAllGlobals())
const detail = { ...incident, status: 'IN_PROGRESS', locationSource: 'MANUAL', accuracyMeters: 0, normalizedAddress: '' } as Incident
function IncidentIntervention({ revision, ...props }: Omit<ComponentProps<typeof Intervention>, 'available'> & { revision: number }) {
  const available = useAvailableActions(props.incident.id, revision, props.ready)
  return <Intervention {...props} available={available} />
}
function mount(onChanged = vi.fn()) {
  return { ...render(<IncidentIntervention incident={detail} userId={3} ready revision={0} onChanged={onChanged} />), onChanged }
}
describe('Ficha de intervención', () => {
  it('regression: 503 del almacén conserva la evidencia y permite reintentarla manualmente sin repetir el comentario', async () => {
    let unavailable = true
    const comment = vi.fn(() => HttpResponse.json({ id: 8 }, { status: 201 }))
    const upload = vi.fn(() => unavailable ? problem(503, 'ATTACHMENT_STORAGE_UNAVAILABLE') : HttpResponse.json({ id: 9 }, { status: 201 }))
    server.use(http.post('*/api/v1/incidents/42/comments', comment), http.post('*/api/v1/incidents/42/attachments', upload))
    mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Visita confirmada')
    await userEvent.upload(screen.getByLabelText('Evidencia de intervención'), new NodeFile(['png'], 'visita.png', { type: 'image/png' }) as unknown as File)
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
    await screen.findByText('El almacén de archivos no está disponible.')
    expect(screen.getByText('Comentario guardado. La evidencia sigue pendiente.')).toBeInTheDocument()
    expect(screen.queryByText('Resultado sin confirmar. Comprueba el historial antes de repetir el envío.')).not.toBeInTheDocument()
    expect((screen.getByLabelText('Evidencia de intervención') as HTMLInputElement).files?.[0].name).toBe('visita.png')
    expect(upload).toHaveBeenCalledTimes(1)
    unavailable = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar evidencia' }))
    await screen.findByText('Intervención guardada. El trabajo sigue en curso.')
    expect(comment).toHaveBeenCalledTimes(1)
    expect(upload).toHaveBeenCalledTimes(2)
  })
  it('con RESOLVE habilita el editor y conserva campos durante un refresco', async () => {
    const view = mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Falta una pieza')
    view.rerender(<IncidentIntervention incident={detail} userId={3} ready={false} revision={1} onChanged={view.onChanged} />)
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Falta una pieza')
    expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeDisabled()
    view.rerender(<IncidentIntervention incident={detail} userId={3} ready revision={1} onChanged={view.onChanged} />)
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Falta una pieza')
  })
  it('sin RESOLVE no hay ficha, aunque la incidencia esté en curso', async () => {
    const actions = vi.fn(() => HttpResponse.json({ actions: [], canContribute: false }))
    server.use(http.get('*/api/v1/incidents/42/available-actions', actions))
    const view = mount()
    await waitFor(() => expect(actions).toHaveBeenCalledTimes(1))
    await waitFor(() => expect(view.container).toBeEmptyDOMElement())
  })
  it('si deja de venir RESOLVE conserva el borrador y no deja enviarlo', async () => {
    const view = mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Borrador')
    respondActions([])
    view.rerender(<IncidentIntervention incident={detail} userId={3} ready revision={1} onChanged={view.onChanged} />)
    await screen.findByText('Ya no puedes actuar en este trabajo. El borrador se conserva sin enviarlo.')
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Borrador')
    expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeDisabled()
  })
  it('valida vacío y registra una visita sin resolver', async () => {
    const comment = vi.fn(() => HttpResponse.json({ id: 8 }, { status: 201 }))
    const resolve = vi.fn(() => HttpResponse.json({ ...detail, status: 'RESOLVED' }))
    server.use(http.post('*/api/v1/incidents/42/comments', comment), http.post('*/api/v1/incidents/42:resolve', resolve))
    const { onChanged } = mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
    await screen.findByText('Añade un comentario o un archivo.')
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Falta una pieza')
    screen.getByRole('button', { name: 'Guardar intervención' }).focus()
    await userEvent.keyboard('{Enter}')
    await screen.findByText('Intervención guardada. El trabajo sigue en curso.')
    expect(comment).toHaveBeenCalledTimes(1)
    expect(resolve).not.toHaveBeenCalled()
    expect(onChanged).toHaveBeenCalledTimes(1)
  })
  it('archivo fallido muestra parcial y reintenta solo evidencia', async () => {
    let fail = true
    const comment = vi.fn(() => HttpResponse.json({ id: 8 }))
    server.use(http.post('*/api/v1/incidents/42/comments', comment),
      http.post('*/api/v1/incidents/42/attachments', () => fail ? problem(413, 'PAYLOAD_TOO_LARGE') : HttpResponse.json({ id: 9 })))
    mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Visita')
    await userEvent.upload(screen.getByLabelText('Evidencia de intervención'), new NodeFile(['png'], 'visita.png', { type: 'image/png' }) as unknown as File)
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
    await screen.findByText('Comentario guardado. La evidencia sigue pendiente.')
    await screen.findByText('El archivo supera los 20 MB.')
    expect(screen.getByLabelText('Comentario de intervención')).toBeDisabled()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar evidencia' }))
    await screen.findByText('Intervención guardada. El trabajo sigue en curso.')
    expect(comment).toHaveBeenCalledTimes(1)
  })
  it('respuesta perdida ofrece comprobar historial sin repetir el POST', async () => {
    const comment = vi.fn(() => HttpResponse.error())
    server.use(http.post('*/api/v1/incidents/42/comments', comment))
    const { onChanged } = mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Visita')
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
    await screen.findByText('Resultado sin confirmar. Comprueba el historial antes de repetir el envío.')
    await userEvent.click(screen.getByRole('button', { name: 'Comprobar historial' }))
    expect(comment).toHaveBeenCalledTimes(1)
    expect(onChanged).toHaveBeenCalledTimes(1)
  })
  it('bloquea resolución con borrador; cancelar conserva nota y descartar es explícito', async () => {
    const resolve = vi.fn(() => HttpResponse.json({ ...detail, status: 'RESOLVED' }))
    server.use(http.post('*/api/v1/incidents/42:resolve', resolve))
    mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Borrador')
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await screen.findByText('Guarda o descarta el borrador antes de registrar la resolución.')
    expect(screen.queryByLabelText('Nota de resolución')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Borrador')
    await userEvent.click(screen.getByRole('button', { name: 'Descartar borrador' }))
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await userEvent.type(screen.getByLabelText('Nota de resolución'), 'Reparación realizada')
    await userEvent.click(screen.getByRole('button', { name: 'Volver al editor' }))
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    expect(screen.getByLabelText('Nota de resolución')).toHaveValue('Reparación realizada')
    expect(resolve).not.toHaveBeenCalled()
  })
  it('dice quién leerá el comentario y la nota (spec lifecycle/027, criterio 30)', async () => {
    mount()
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    expect(screen.getByLabelText('Comentario de intervención')).toHaveAccessibleDescription(expect.stringContaining('Lo verán todas las personas que la hayan reportado'))
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    expect(screen.getByLabelText('Nota de resolución')).toHaveAccessibleDescription(expect.stringContaining('Lo verán todas las personas que la hayan reportado'))
  })
  it('sin RETURN no ofrece "Devolver"', async () => {
    mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    expect(screen.queryByRole('button', { name: 'Devolver' })).not.toBeInTheDocument()
  })
  it.each(['texto', 'archivo'])('con un %s sin guardar no deja devolver; al descartarlo, devuelve con motivo (spec lifecycle/027, criterio 26)', async kind => {
    respondActions(['RESOLVE', 'RETURN'])
    const confirmedAt = '2026-12-04T10:01:00Z'
    const giveBack = vi.fn(async ({ request }: { request: Request }) => {
      expect(await request.json()).toEqual({ reason: 'Falta una pieza' })
      return HttpResponse.json({ ...detail, status: 'ASSIGNED', updatedAt: confirmedAt })
    })
    server.use(http.post('*/api/v1/incidents/42:return', giveBack))
    const view = mount()
    const button = await screen.findByRole('button', { name: 'Devolver' })
    await waitFor(() => expect(button).toBeEnabled())
    if (kind === 'texto') await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Borrador')
    else await userEvent.upload(screen.getByLabelText('Evidencia de intervención'), new NodeFile(['png'], 'visita.png', { type: 'image/png' }) as unknown as File)

    await userEvent.click(button)
    expect(await screen.findByText('Guarda o descarta el borrador antes de devolverla.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Descartar borrador' }))
    await userEvent.click(screen.getByRole('button', { name: 'Devolver' }))
    expect(screen.getByLabelText('Motivo')).toHaveAccessibleDescription(expect.stringContaining('Solo lo ve el personal'))
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(screen.getByText('Escribe el motivo.')).toBeInTheDocument()
    expect(giveBack).not.toHaveBeenCalled()
    await userEvent.type(screen.getByLabelText('Motivo'), 'Falta una pieza')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByText('Incidencia devuelta.')).toBeInTheDocument()
    expect(giveBack).toHaveBeenCalledTimes(1)
    expect(view.onChanged).toHaveBeenCalledTimes(1)
    respondActions(['START'])
    view.rerender(<IncidentIntervention incident={{ ...detail, status: 'ASSIGNED', updatedAt: confirmedAt } as Incident} userId={3} ready revision={1} onChanged={view.onChanged} />)
    expect(screen.getByText('Incidencia devuelta.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Comentario de intervención')).not.toBeInTheDocument()
  })
  it.each([[403, 'FORBIDDEN'], [404, 'INCIDENT_NOT_FOUND']] as const)('un %s al devolver avisa y recarga la incidencia', async (status, code) => {
    respondActions(['RESOLVE', 'RETURN'])
    server.use(http.post('*/api/v1/incidents/42:return', () => problem(status, code)))
    const view = mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Devolver' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Devolver' }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'Falta una pieza')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(view.onChanged).toHaveBeenCalledTimes(1)
    expect(screen.queryByText('Incidencia devuelta.')).not.toBeInTheDocument()
  })
  it('un 409 al devolver avisa, conserva el motivo y permite actualizar', async () => {
    respondActions(['RESOLVE', 'RETURN'])
    server.use(http.post('*/api/v1/incidents/42:return', () => problem(409, 'INVALID_STATUS_TRANSITION')))
    const view = mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Devolver' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Devolver' }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'Falta una pieza')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Otra persona ha cambiado la incidencia mientras tanto.')
    expect(screen.getByLabelText('Motivo')).toHaveValue('Falta una pieza')
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    expect(view.onChanged).toHaveBeenCalledTimes(1)
  })
  it.each([403, 409, 422])('error %s al resolver conserva nota y no inventa éxito', async status => {
    server.use(http.post('*/api/v1/incidents/42:resolve', () => problem(status, status === 403 ? 'FORBIDDEN' : status === 409 ? 'INVALID_STATUS_TRANSITION' : 'VALIDATION_ERROR')))
    mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await userEvent.type(screen.getByLabelText('Nota de resolución'), 'Nota que se conserva')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar resolución' }))
    const alert = await screen.findByRole('alert')
    if (status === 403) expect(alert).toHaveTextContent('Solo el técnico que la empezó puede resolverla.')
    expect(screen.getByLabelText('Nota de resolución')).toHaveValue('Nota que se conserva')
    expect(screen.queryByText('Incidencia resuelta.')).not.toBeInTheDocument()
  })
  it('resuelve con el contrato real de P3 y mantiene confirmación tras el refresco', async () => {
    const resolve = vi.fn(async ({ request }: { request: Request }) => {
      expect(await request.json()).toEqual({ reason: 'Trabajo completado' })
      return HttpResponse.json({ ...detail, status: 'RESOLVED' })
    })
    server.use(http.post('*/api/v1/incidents/42:resolve', resolve))
    const view = mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await userEvent.type(screen.getByLabelText('Nota de resolución'), 'Trabajo completado')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar resolución' }))
    await screen.findByText('Incidencia resuelta.')
    respondActions([])
    view.rerender(<IncidentIntervention incident={{ ...detail, status: 'RESOLVED' }} userId={3} ready revision={1} onChanged={view.onChanged} />)
    expect(screen.getByText('Incidencia resuelta.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Comentario de intervención')).not.toBeInTheDocument()
    expect(view.onChanged).toHaveBeenCalledTimes(1)
  })
  it('regression: una resolución concurrente conserva la nota visible y bloqueada tras el 409', async () => {
    const resolve = vi.fn(() => problem(409, 'INVALID_STATUS_TRANSITION'))
    server.use(http.post('*/api/v1/incidents/42:resolve', resolve))
    const view = mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await userEvent.type(screen.getByLabelText('Nota de resolución'), 'Nota conservada tras conflicto')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar resolución' }))
    await screen.findByRole('alert')
    respondActions([])
    view.rerender(<IncidentIntervention incident={{ ...detail, status: 'RESOLVED' }} userId={3} ready revision={1} onChanged={view.onChanged} />)
    await screen.findByText('Ya no puedes actuar en este trabajo. El borrador se conserva sin enviarlo.')
    expect(screen.getByLabelText('Nota de resolución')).toHaveValue('Nota conservada tras conflicto')
    expect(screen.getByRole('button', { name: 'Confirmar resolución' })).toBeDisabled()
    expect(screen.queryByText('Incidencia resuelta.')).not.toBeInTheDocument()
    expect(resolve).toHaveBeenCalledTimes(1)
    await userEvent.click(screen.getByRole('button', { name: 'Volver al editor' }))
    expect(screen.getByText('Nota conservada: Nota conservada tras conflicto')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeDisabled()
  })
  it('regression: detecta un nuevo trabajo en curso aunque no observe los estados intermedios', async () => {
    const confirmedAt = '2026-12-04T10:01:00Z'
    let offered = ['RESOLVE']
    const actions = vi.fn(() => HttpResponse.json({ actions: offered, canContribute: true }))
    server.use(http.get('*/api/v1/incidents/42/available-actions', actions),
      http.post('*/api/v1/incidents/42:resolve', () => HttpResponse.json({ ...detail, status: 'RESOLVED', updatedAt: confirmedAt })))
    const view = mount()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await userEvent.type(screen.getByLabelText('Nota de resolución'), 'Primera reparación')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar resolución' }))
    await screen.findByText('Incidencia resuelta.')
    const resolved = { ...detail, status: 'RESOLVED', updatedAt: confirmedAt } as Incident
    offered = []
    view.rerender(<IncidentIntervention incident={resolved} userId={3} ready revision={1} onChanged={view.onChanged} />)
    await waitFor(() => expect(actions).toHaveBeenCalledTimes(2))
    expect(screen.getByText('Incidencia resuelta.')).toBeInTheDocument()
    offered = ['RESOLVE']
    view.rerender(<IncidentIntervention incident={{ ...detail, updatedAt: '2026-12-04T10:04:00Z' }} userId={3} ready revision={2} onChanged={view.onChanged} />)
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    expect(screen.queryByText('Incidencia resuelta.')).not.toBeInTheDocument()
    expect(actions).toHaveBeenCalledTimes(3)
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Nueva visita')
    view.rerender(<IncidentIntervention incident={{ ...detail, updatedAt: '2026-12-04T10:04:00Z' }} userId={3} ready={false} revision={3} onChanged={view.onChanged} />)
    expect(screen.queryByText('Incidencia resuelta.')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Nueva visita')
    expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeDisabled()
  })
})

describe('Ficha de intervención: evidencia con Idempotency-Key (spec frontend/024)', () => {
  const UNCERTAIN = 'Resultado sin confirmar. Comprueba el historial antes de repetir el envío.'
  const PENDING_TITLE = 'Recibido, se está terminando de guardar.'
  async function fill() {
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Visita')
    await userEvent.upload(screen.getByLabelText('Evidencia de intervención'), new NodeFile(['png'], 'visita.png', { type: 'image/png' }) as unknown as File)
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
  }

  it('criterios 5 y 9: un 202 avisa de que está pendiente y "Comprobar" confirma el archivo', async () => {
    const comment = vi.fn(() => HttpResponse.json({ id: 8 }, { status: 201 }))
    const upload = vi.fn(() => HttpResponse.json({ idempotencyKey: 'clave', status: 'PENDING' }, { status: 202 }))
    const check = vi.fn(() => HttpResponse.json({ idempotencyKey: 'clave', status: 'AVAILABLE', attachment: { id: 9 } }))
    server.use(http.post('*/api/v1/incidents/42/comments', comment), http.post('*/api/v1/incidents/42/attachments', upload),
      http.get('*/api/v1/incidents/42/attachment-uploads/:key', check))
    mount()
    await fill()
    expect(await screen.findByText(PENDING_TITLE)).toBeInTheDocument()
    expect(screen.queryByText('Archivo añadido.')).not.toBeInTheDocument()
    expect(screen.queryByText(/Intervención guardada/)).not.toBeInTheDocument()
    expect(screen.queryByText(UNCERTAIN)).not.toBeInTheDocument()
    expect(check).not.toHaveBeenCalled()

    await userEvent.click(screen.getByRole('button', { name: 'Comprobar' }))
    expect(await screen.findByText('Archivo añadido.')).toBeInTheDocument()
    expect(screen.queryByText(PENDING_TITLE)).not.toBeInTheDocument()
    expect(comment).toHaveBeenCalledTimes(1)
    expect(upload).toHaveBeenCalledTimes(1)
    expect(check).toHaveBeenCalledTimes(1)
  })
  it('criterios 2 y 9: una respuesta perdida en la evidencia no enseña el aviso del comentario y reintenta con la misma clave', async () => {
    const keys: (string | null)[] = []
    server.use(http.post('*/api/v1/incidents/42/comments', () => HttpResponse.json({ id: 8 }, { status: 201 })),
      http.post('*/api/v1/incidents/42/attachments', ({ request }) => {
        keys.push(request.headers.get('Idempotency-Key'))
        return keys.length === 1 ? HttpResponse.error() : HttpResponse.json({ id: 9 }, { status: 201 })
      }))
    mount()
    await fill()
    expect(await screen.findByText('No hay conexión con el servidor.')).toBeInTheDocument()
    expect(screen.queryByText(UNCERTAIN)).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar evidencia' }))
    await screen.findByText('Intervención guardada. El trabajo sigue en curso.')
    expect(keys[0]).toBeTruthy()
    expect(keys[1]).toBe(keys[0])
  })
})
