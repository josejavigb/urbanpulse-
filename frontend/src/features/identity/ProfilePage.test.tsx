import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { loadSession } from '../../session/storage'
import { renderApp } from '../../test/renderApp'
import { server, startApiServer, users } from '../../test/server'

startApiServer()

describe('Perfil', () => {
  it('muestra el nombre, el correo y el rol', async () => {
    renderApp('/profile', 'TECHNICIAN')

    expect(await screen.findByText('Técnica de ejemplo')).toBeInTheDocument()
    expect(screen.getByText('tecnico@urbanpulse.dev')).toBeInTheDocument()
    expect(screen.getByText('Técnico', { selector: 'dd' })).toBeInTheDocument()
  })

  it('el técnico ve sus departamentos en el orden de la API (criterio 1 de frontend/016)', async () => {
    renderApp('/profile', 'TECHNICIAN')

    expect(await screen.findByText('Departamentos')).toBeInTheDocument()
    expect(screen.getByText('Alumbrado público, Vía pública', { selector: 'dd' })).toBeInTheDocument()
  })

  it('el técnico sin departamentos ve "Sin departamento" (criterio 1 de frontend/016)', async () => {
    server.use(http.get('*/api/v1/users/me', () => HttpResponse.json({ ...users.TECHNICIAN, departments: [] })))
    renderApp('/profile', 'TECHNICIAN')

    expect(await screen.findByText('Sin departamento', { selector: 'dd' })).toBeInTheDocument()
  })

  it('quien no es técnico no ve la fila "Departamentos" (criterio 2 de frontend/016)', async () => {
    renderApp('/profile', 'OPERATOR')

    expect(await screen.findByText('Operador de ejemplo')).toBeInTheDocument()
    expect(screen.queryByText('Departamentos')).not.toBeInTheDocument()
  })

  it('"Salir" borra la sesión y vuelve a entrar', async () => {
    const router = renderApp('/profile', 'CITIZEN')
    await screen.findByText('Ciudadana de ejemplo')

    await userEvent.click(screen.getByRole('button', { name: 'Salir' }))

    expect(await screen.findByRole('heading', { name: 'Entrar' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toBeNull()
    expect(loadSession()).toBeNull()
  })
})
