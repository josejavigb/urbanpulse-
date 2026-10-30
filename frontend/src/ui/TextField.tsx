import { useId } from 'react'
import type { InputHTMLAttributes } from 'react'
import './ui.css'

type Props = Omit<InputHTMLAttributes<HTMLInputElement & HTMLTextAreaElement>, 'onChange' | 'value'> & {
  label: string
  value: string
  onChange: (value: string) => void
  error?: string
  /** Área de texto en lugar de una línea */
  multiline?: boolean
  /** Con maxLength, muestra el contador "31 / 2000" */
  showCounter?: boolean
}

export function TextField({ label, value, onChange, error, multiline = false, showCounter = false, maxLength, id, ...rest }: Props) {
  const generatedId = useId()
  const fieldId = id ?? generatedId
  const errorId = `${fieldId}-error`
  const counterId = `${fieldId}-counter`
  const describedBy = [error ? errorId : '', showCounter && maxLength ? counterId : ''].filter(Boolean).join(' ') || undefined
  const common = {
    id: fieldId,
    className: 'up-field__control',
    value,
    maxLength,
    'aria-invalid': error ? true : undefined,
    'aria-describedby': describedBy,
    ...rest,
  }
  return (
    <div className="up-field">
      <label className="up-field__label" htmlFor={fieldId}>{label}</label>
      {multiline
        ? <textarea {...common} onChange={event => onChange(event.target.value)} />
        : <input {...common} onChange={event => onChange(event.target.value)} />}
      {showCounter && maxLength ? <span id={counterId} className="up-field__counter">{value.length} / {maxLength}</span> : null}
      {error ? <span id={errorId} className="up-field__error">{error}</span> : null}
    </div>
  )
}
