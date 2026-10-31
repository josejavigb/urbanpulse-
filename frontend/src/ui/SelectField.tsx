import { useId } from 'react'
import type { SelectHTMLAttributes } from 'react'
import './ui.css'

/** Una opción del desplegable: el valor que se envía y el texto que se ve (por ejemplo, un id y un nombre de la API). */
export type SelectOption = { value: string; label: string }

type Props = Omit<SelectHTMLAttributes<HTMLSelectElement>, 'onChange' | 'value' | 'children'> & {
  label: string
  value: string
  onChange: (value: string) => void
  options: SelectOption[]
  /** Primera opción, con valor vacío, mientras no se elige nada: "Elige un departamento", "Elige la categoría"… */
  placeholder?: string
  error?: string
}

/**
 * Desplegable con etiqueta y error enlazado con aria-describedby, como TextField. El placeholder es una opción más con
 * valor "": quien lo usa decide si es obligatorio elegir otra (required o su propia validación).
 */
export function SelectField({ label, value, onChange, options, placeholder, error, id, ...rest }: Props) {
  const generatedId = useId()
  const fieldId = id ?? generatedId
  const errorId = `${fieldId}-error`
  return (
    <div className="up-field">
      <label className="up-field__label" htmlFor={fieldId}>{label}</label>
      <select
        id={fieldId}
        className="up-field__control"
        value={value}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? errorId : undefined}
        {...rest}
        onChange={event => onChange(event.target.value)}
      >
        {placeholder !== undefined ? <option value="">{placeholder}</option> : null}
        {options.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
      </select>
      {error ? <span id={errorId} className="up-field__error">{error}</span> : null}
    </div>
  )
}
