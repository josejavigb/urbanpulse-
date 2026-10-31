import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { EmailPreferenceToggle } from './EmailPreferenceToggle'

startApiServer()

// GET con el valor guardado y PUT con la respuesta que pida cada test; devuelve los cuerpos del PUT
function preferenceResponds(saved: boolean, put?: { status: number; code: string }): unknown[] {
  const bodies: unknown[] = []
  server.use(
    http.get('*/api/v1/notification-preferences', () => HttpResponse.json({ emailEnabled: saved })),
    http.put('*/api/v1/notification-preferences', async ({ request }) => {
      const body = await request.json() as { emailEnabled: boolean }
      bodies.push(body)
      return put
        ? HttpResponse.json({ status: put.status, code: put.code, requestId: 'req-test' }, { status: put.status })
        : HttpResponse.json({ emailEnabled: body.emailEnabled })
    }),
  )
  return bodies
}

const toggle = () => screen.getByRole('switch', { name: 'Recibir también por correo' })

describe('EmailPreferenceToggle (spec frontend/003, criterio 6)', () => {
  it.each([false, true])('arranca con el valor guardado (%s) y deshabilitado mientras lo lee', async saved => {
    preferenceResponds(saved)
    render(<EmailPreferenceToggle />)

    expect(toggle()).toBeDisabled()
    expect(screen.getByText('Cargando…')).toBeInTheDocument()
    await waitFor(() => expect(toggle()).toBeEnabled())
    expect(toggle()).toHaveProperty('checked', saved)
    expect(screen.queryByText('Cargando…')).not.toBeInTheDocument()
  })

  it('al activarlo manda PUT { emailEnabled: true } y queda activado', async () => {
    const bodies = preferenceResponds(false)
    render(<EmailPreferenceToggle />)
    await waitFor(() => expect(toggle()).toBeEnabled())

    await userEvent.setup().click(toggle())

    await waitFor(() => expect(toggle()).toBeEnabled())
    expect(bodies).toEqual([{ emailEnabled: true }])
    expect(toggle()).toBeChecked()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('mientras se guarda queda deshabilitado', async () => {
    let answer: () => void = () => undefined
    server.use(
      http.get('*/api/v1/notification-preferences', () => HttpResponse.json({ emailEnabled: false })),
      http.put('*/api/v1/notification-preferences', () => new Promise<Response>(resolve => {
        answer = () => resolve(HttpResponse.json({ emailEnabled: true }))
      })),
    )
    render(<EmailPreferenceToggle />)
    await waitFor(() => expect(toggle()).toBeEnabled())

    await userEvent.setup().click(toggle())

    await waitFor(() => expect(toggle()).toBeDisabled())
    answer()
    await waitFor(() => expect(toggle()).toBeEnabled())
    expect(toggle()).toBeChecked()
  })

  it.each([
    [500, 'INTERNAL_ERROR', 'Ha fallado algo en el servidor.'],
    [422, 'VALIDATION_ERROR', 'Revisa los campos marcados.'],
  ])('si el PUT responde %i, vuelve a su valor y muestra el error por su code', async (status, code, text) => {
    preferenceResponds(false, { status, code })
    render(<EmailPreferenceToggle />)
    await waitFor(() => expect(toggle()).toBeEnabled())

    await userEvent.setup().click(toggle())

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(toggle()).not.toBeChecked()
    expect(toggle()).toBeEnabled()
    expect(toggle()).toHaveAccessibleDescription(expect.stringContaining(text))
  })

  it('si no se puede leer la preferencia, muestra el error sin interruptor, y "Reintentar" la vuelve a pedir', async () => {
    let calls = 0
    server.use(http.get('*/api/v1/notification-preferences', () => {
      calls += 1
      return calls === 1
        ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })
        : HttpResponse.json({ emailEnabled: true })
    }))
    render(<EmailPreferenceToggle />)

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    expect(screen.queryByRole('switch')).not.toBeInTheDocument()

    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }))

    await waitFor(() => expect(toggle()).toBeChecked())
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
