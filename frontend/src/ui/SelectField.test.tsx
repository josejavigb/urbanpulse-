import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { SelectField } from './SelectField'

// Como llegan de la API: un id y un nombre
const CATEGORIES = [{ value: '3', label: 'Alumbrado' }, { value: '4', label: 'Limpieza' }]

function Category({ error, disabled }: { error?: string; disabled?: boolean }) {
  const [value, setValue] = useState('')
  return (
    <>
      <SelectField label="Categoría" value={value} onChange={setValue} options={CATEGORIES} placeholder="Elige la categoría" error={error} disabled={disabled} required />
      <p>elegida: {value || 'ninguna'}</p>
    </>
  )
}

describe('SelectField', () => {
  it('asocia la etiqueta al desplegable', () => {
    render(<Category />)
    expect(screen.getByRole('combobox', { name: 'Categoría' })).toBeRequired()
  })

  it('empieza en la opción inicial configurable, con valor vacío, y después las opciones', () => {
    render(<Category />)
    const select = screen.getByLabelText('Categoría')
    expect(within(select).getAllByRole('option').map(option => [option.getAttribute('value'), option.textContent])).toEqual([
      ['', 'Elige la categoría'], ['3', 'Alumbrado'], ['4', 'Limpieza'],
    ])
    expect(select).toHaveValue('')
  })

  it('sin placeholder no añade ninguna opción vacía', () => {
    render(<SelectField label="Prioridad" value="3" onChange={() => undefined} options={CATEGORIES} />)
    expect(within(screen.getByLabelText('Prioridad')).getAllByRole('option')).toHaveLength(2)
  })

  it('al elegir una opción llama a onChange con su valor', async () => {
    render(<Category />)
    await userEvent.setup().selectOptions(screen.getByLabelText('Categoría'), 'Limpieza')
    expect(screen.getByText('elegida: 4')).toBeInTheDocument()
  })

  it('enlaza el error con el desplegable', () => {
    render(<Category error="Elige una categoría." />)
    const select = screen.getByLabelText('Categoría')
    expect(select).toHaveAttribute('aria-invalid', 'true')
    expect(select).toHaveAccessibleDescription('Elige una categoría.')
  })

  it('sin error no marca el campo como inválido', () => {
    render(<Category />)
    const select = screen.getByLabelText('Categoría')
    expect(select).not.toHaveAttribute('aria-invalid')
    expect(select).not.toHaveAttribute('aria-describedby')
  })

  it('deshabilitado no deja elegir', async () => {
    render(<Category disabled />)
    const select = screen.getByLabelText('Categoría')
    expect(select).toBeDisabled()
    await userEvent.setup().selectOptions(select, 'Limpieza').catch(() => undefined)
    expect(screen.getByText('elegida: ninguna')).toBeInTheDocument()
  })
})
