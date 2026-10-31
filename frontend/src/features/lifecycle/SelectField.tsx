import { useId } from 'react'
import '../../ui/ui.css'

export type Option = { value: string; label: string }

type Props = { label: string; value: string; onChange: (value: string) => void; options: Option[]; error?: string }

/** Un desplegable con etiqueta y error enlazado, con las clases de los campos de la base (como TextField). */
export function SelectField({ label, value, onChange, options, error }: Props) {
  const id = useId()
  const errorId = `${id}-error`
  return (
    <div className="up-field">
      <label className="up-field__label" htmlFor={id}>{label}</label>
      <select
        id={id}
        className="up-field__control"
        value={value}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? errorId : undefined}
        onChange={event => onChange(event.target.value)}
      >
        {options.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
      </select>
      {error ? <span id={errorId} className="up-field__error">{error}</span> : null}
    </div>
  )
}
