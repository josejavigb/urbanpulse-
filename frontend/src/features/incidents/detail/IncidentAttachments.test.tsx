/// <reference types="node" />
import { render, screen, waitFor } from '@testing-library/react'
import { File as NodeFile } from 'node:buffer'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { saveSession } from '../../../session/storage'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { AttachmentMedia } from './IncidentAttachments'
import { incident, installDetail, problem } from './testFixtures'

vi.mock('./IncidentLocation', () => ({ IncidentLocation: () => <div>Ubicación</div> }))
const OriginalURL = URL
const create = vi.fn(() => 'blob:p5-photo')
const revoke = vi.fn()
const photo = { id: 8, incidentId: 42, uploaderId: 1, contentType: 'image/png', sizeBytes: 4, sha256: 'hash', createdAt: incident.createdAt }
startApiServer()
beforeEach(() => {
  create.mockClear(); revoke.mockClear()
  vi.stubGlobal('URL', Object.assign(class extends OriginalURL {}, { createObjectURL: create, revokeObjectURL: revoke }))
  installDetail()
})
afterEach(() => vi.unstubAllGlobals())

describe('Adjuntos del detalle', () => {
  it('descarga foto con Authorization y revoca URL al desmontar', async () => {
    saveSession('token-1', 3600)
    server.use(http.get('*/api/v1/attachments/8/content', ({ request }) => {
      expect(request.headers.get('Authorization')).toBe('Bearer token-1')
      expect(request.url).not.toContain('token-1')
      return new HttpResponse(new Uint8Array([137, 80, 78, 71]), { headers: { 'Content-Type': 'image/png' } })
    }))
    const view = render(<AttachmentMedia attachment={photo} />)
    expect(await screen.findByRole('img', { name: 'Foto adjunta 8' })).toHaveAttribute('src', 'blob:p5-photo')
    view.unmount()
    expect(revoke).toHaveBeenCalledWith('blob:p5-photo')
  })
  it('vídeo autenticado usa controles y no reproducción automática', async () => {
    server.use(http.get('*/api/v1/attachments/8/content', () => new HttpResponse(new Uint8Array([1]), { headers: { 'Content-Type': 'video/mp4' } })))
    render(<AttachmentMedia attachment={{ ...photo, contentType: 'video/mp4' }} />)
    const video = await screen.findByLabelText('Vídeo adjunto 8')
    expect(video).toHaveAttribute('controls')
    expect(video).not.toHaveAttribute('autoplay')
  })
  it('descarga cancelada no crea object URL tras salir', async () => {
    let started = false
    server.use(http.get('*/api/v1/attachments/8/content', async () => { started = true; await delay(100); return new HttpResponse('foto') }))
    const view = render(<AttachmentMedia attachment={photo} />)
    await waitFor(() => expect(started).toBe(true))
    view.unmount()
    await delay(120)
    expect(create).not.toHaveBeenCalled()
  })
  it('fallo de archivo permite reintentar por code sin detalle interno', async () => {
    let fail = true
    server.use(http.get('*/api/v1/attachments/8/content', () => fail ? problem(404, 'ATTACHMENT_NOT_FOUND') : new HttpResponse('foto')))
    render(<AttachmentMedia attachment={photo} />)
    await screen.findByText('No se ha encontrado el archivo.')
    expect(screen.queryByText('DETALLE INTERNO')).not.toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar archivo 8' }))
    expect(await screen.findByRole('img')).toBeInTheDocument()
  })
  it('página de metadatos carga más con su cursor', async () => {
    const cursors: (string | null)[] = []
    server.use(http.get('*/api/v1/incidents/42/attachments', ({ request }) => {
      const token = new OriginalURL(request.url).searchParams.get('pageToken'); cursors.push(token)
      return HttpResponse.json(token ? { items: [{ ...photo, id: 9 }] } : { items: [photo], nextPageToken: 'foto +/=' })
    }), http.get('*/api/v1/attachments/:id/content', () => new HttpResponse('foto')))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más archivos' }))
    expect(await screen.findByRole('img', { name: 'Foto adjunta 9' })).toBeInTheDocument()
    expect(cursors).toEqual([null, 'foto +/='])
  })
  it('subida JPEG manda FormData y confirma éxito', async () => {
    // fetch/MSW usan las streams nativas de Node; la File de jsdom no las implementa.
    const nativeForm = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
    vi.stubGlobal('FormData', nativeForm.constructor)
    vi.stubGlobal('File', NodeFile)
    const post = vi.fn(async ({ request }: { request: Request }) => {
      const data = await request.formData()
      expect((data.get('file') as File).name).toBe('prueba.jpg')
      expect(request.headers.get('Authorization')).toBe('Bearer token-1')
      return HttpResponse.json(photo, { status: 201 })
    })
    server.use(http.post('*/api/v1/incidents/42/attachments', post))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.upload(await screen.findByLabelText('Añadir foto o vídeo'), new NodeFile(['foto'], 'prueba.jpg', { type: 'image/jpeg' }) as unknown as File)
    await userEvent.click(screen.getByRole('button', { name: 'Añadir archivo' }))
    expect(await screen.findByText('Archivo añadido.')).toBeInTheDocument()
    expect(post).toHaveBeenCalledTimes(1)
  })
  it.each(['type', 'size'] as const)('valida %s antes de subir', async kind => {
    const post = vi.fn(() => HttpResponse.json(photo))
    server.use(http.post('*/api/v1/incidents/42/attachments', post))
    renderApp('/incidents/42', 'CITIZEN')
    const file = new File(['contenido'], kind === 'type' ? 'documento.html' : 'grande.png', { type: kind === 'type' ? 'text/html' : 'image/png' })
    if (kind === 'size') Object.defineProperty(file, 'size', { value: 20 * 1024 * 1024 + 1 })
    await userEvent.setup({ applyAccept: false }).upload(await screen.findByLabelText('Añadir foto o vídeo'), file)
    await userEvent.click(screen.getByRole('button', { name: 'Añadir archivo' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(kind === 'type' ? 'Solo se admiten' : 'máximo 20 MB')
    expect(post).not.toHaveBeenCalled()
  })
  it.each([[413, 'PAYLOAD_TOO_LARGE', 'El archivo supera los 20 MB.'], [409, 'INCIDENT_NOT_ACCEPTING_ATTACHMENTS', 'Esta incidencia ya no admite archivos.']] as const)
  ('subida rechazada %s muestra el code sin repetirla automáticamente', async (status, code, title) => {
    const nativeForm = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
    vi.stubGlobal('FormData', nativeForm.constructor); vi.stubGlobal('File', NodeFile)
    const post = vi.fn(() => problem(status, code))
    server.use(http.post('*/api/v1/incidents/42/attachments', post))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.upload(await screen.findByLabelText('Añadir foto o vídeo'), new NodeFile(['foto'], 'prueba.jpg', { type: 'image/jpeg' }) as unknown as File)
    await userEvent.click(screen.getByRole('button', { name: 'Añadir archivo' }))
    expect(await screen.findByText(title)).toBeInTheDocument()
    expect(post).toHaveBeenCalledTimes(1)
    expect(screen.queryByText('DETALLE INTERNO')).not.toBeInTheDocument()
  })
})
