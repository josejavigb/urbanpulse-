import { SelectField } from '../../ui/SelectField'
import type { ListState } from './useAssignLists'

const ANY = 'Cualquiera del departamento'

type Props<T> = {
  label: string
  list: ListState<T>
  optionsOf: (list: T[]) => { value: string; label: string }[]
  value: string
  onChange: (value: string) => void
  error?: string
  loadingText: string
  failedText: string
  emptyText: string
}

/** El desplegable del técnico o del equipo; mientras carga, si falla o si no hay ninguno, un aviso en su lugar. */
export function DesigneeField<T>({ label, list, optionsOf, value, onChange, error, loadingText, failedText, emptyText }: Props<T>) {
  if (Array.isArray(list) && list.length > 0) {
    return <SelectField label={label} value={value} onChange={onChange} options={optionsOf(list)} placeholder={ANY} error={error} />
  }
  return (
    <>
      {list === 'error'
        ? <p className="up-lifecycle__hint" role="status">{failedText}</p>
        : <p className="up-lifecycle__hint">{list === 'loading' ? loadingText : emptyText}</p>}
      {/* El rechazo del servidor se sigue viendo aunque no quede desplegable */}
      {error ? <span className="up-field__error">{error}</span> : null}
    </>
  )
}
