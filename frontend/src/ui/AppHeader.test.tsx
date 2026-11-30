import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it } from 'vitest'
import { renderApp } from '../test/renderApp'
import { server, startApiServer } from '../test/server'

startApiServer()
beforeEach(() => {
  server.use(http.get('*/api/v1/notifications/unread-count', () => HttpResponse.json({ unreadCount: 0 })))
})

describe('cabecera común', () => {
  it('mantiene la marca, un título de pantalla y el rol del personal', async () => {
    renderApp('/map', 'OPERATOR')
    await screen.findByRole('heading', { level: 1, name: 'Mapa' })
    const banner = within(screen.getByRole('banner'))
    expect(banner.getByText('UrbanPulse')).toBeInTheDocument()
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1)
    expect(banner.getByRole('link', { name: 'Perfil' })).toHaveAccessibleDescription('Operador')
    expect(screen.queryByRole('button', { name: 'Volver' })).not.toBeInTheDocument()
  })

  it('conserva Volver y su manejador sin perder la marca', async () => {
    server.use(http.get('*/api/v1/incidents/128', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })))
    const router = renderApp('/map', 'OPERATOR')
    await screen.findByRole('heading', { level: 1, name: 'Mapa' })
    await act(() => router.navigate('/incidents/128'))
    expect(await screen.findByRole('heading', { name: 'Incidencia 128' })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Volver' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Mapa' })).toBeInTheDocument()
    expect(screen.getByText('UrbanPulse')).toBeInTheDocument()
  })
})
