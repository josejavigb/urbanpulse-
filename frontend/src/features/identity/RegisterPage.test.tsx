import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { loadSession } from '../../session/storage'
import { renderApp } from '../../test/renderApp'
import { PASSWORD, server, startApiServer, users } from '../../test/server'

startApiServer()

async function fill(fullName: string, email: string, password: string) {
  if (fullName) await userEvent.type(screen.getByLabelText('Nombre'), fullName)
  if (email) await userEvent.type(screen.getByLabelText('Correo electrónico'), email)
  if (password) await userEvent.type(screen.getByLabelText('Contraseña'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Crear cuenta' }))
}

describe('Crear cuenta', () => {
  it('crea la cuenta, entra con ella y va a sus incidencias', async () => {
    // La cuenta nueva entra con la contraseña de los usuarios de ejemplo de MSW
    const router = renderApp('/register')
    await screen.findByRole('heading', { name: 'Crear cuenta' })

    await fill('Ana García', 'ana@example.com', PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: 'Mis incidencias' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents')
    expect(loadSession()).not.toBeNull()
  })

  it('un correo ya usado sale debajo del correo', async () => {
    renderApp('/register')
    await screen.findByRole('heading', { name: 'Crear cuenta' })

    await fill('Ana García', users.CITIZEN.email, PASSWORD)

    expect(await screen.findByText('Ya existe una cuenta con este correo.')).toBeInTheDocument()
    expect(screen.getByLabelText('Correo electrónico')).toHaveAccessibleDescription('Ya existe una cuenta con este correo.')
    expect(loadSession()).toBeNull()
  })

  it('los errors[] del servidor salen debajo de cada campo, con nuestros textos', async () => {
    server.use(http.post('*/api/v1/auth/register', () => HttpResponse.json({
      status: 422, code: 'VALIDATION_ERROR',
      errors: [{ field: 'fullName', message: 'size must be between 0 and 100' }, { field: 'email', message: 'must be a well-formed email address' }],
    }, { status: 422 })))
    renderApp('/register')
    await screen.findByRole('heading', { name: 'Crear cuenta' })

    await fill('Ana García', 'ana@example', PASSWORD)

    expect(await screen.findByText('Escribe tu nombre (hasta 100 caracteres).')).toBeInTheDocument()
    expect(screen.getByLabelText('Correo electrónico')).toHaveAccessibleDescription('Escribe un correo válido.')
    expect(screen.queryByText('must be a well-formed email address')).not.toBeInTheDocument()
  })

  it('valida antes de enviar: nombre, correo y contraseña de 8 a 72 caracteres', async () => {
    renderApp('/register')
    await screen.findByRole('heading', { name: 'Crear cuenta' })

    await fill('', 'no-es-un-correo', 'corta')

    expect(screen.getByLabelText('Nombre')).toHaveAccessibleDescription('Escribe tu nombre (hasta 100 caracteres).')
    expect(screen.getByLabelText('Correo electrónico')).toHaveAccessibleDescription('Escribe un correo válido.')
    expect(screen.getByLabelText('Contraseña')).toHaveAccessibleDescription('La contraseña necesita entre 8 y 72 caracteres (las tildes y la ñ cuentan doble).')
  })
})
