import { useState } from 'react'
import type { ReactNode } from 'react'
import { messageForError } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { setCatalogItemActive } from './adminApi'
import type { CatalogKind } from './adminApi'
import { catalogErrors } from './adminMessages'
import { catalogText } from './catalogText'

type Props = {
  kind: CatalogKind
  item: { id: number; name: string; active: boolean }
  /** Una línea más bajo el nombre, por ejemplo el departamento de una categoría */
  meta?: string
  /** El formulario de edición; close vuelve a la vista normal */
  renderEdit: (close: () => void) => ReactNode
  onChanged: (notice: string) => void
}

/**
 * Un elemento de un catálogo con su estado en texto y sus acciones (spec frontend/008, criterios 3 a 9): editar, dar
 * de baja con confirmación y reactivar sin ella, porque es fácil de deshacer.
 */
export function CatalogItem({ kind, item, meta, renderEdit, onChanged }: Props) {
  const [mode, setMode] = useState<'view' | 'edit' | 'confirm'>('view')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<UserMessage>()
  const text = catalogText[kind]

  async function setActive(active: boolean) {
    setSending(true)
    setError(undefined)
    try {
      await setCatalogItemActive(kind, item.id, active)
      setMode('view')
      onChanged(`«${item.name}» ${active ? text.activated : text.deactivated}.`)
    } catch (failure) {
      setError(messageForError(failure, catalogErrors))
    } finally {
      setSending(false)
    }
  }

  return (
    <li className="up-admin__item">
      <div className="up-admin__item-header">
        <div>
          <strong>{item.name}</strong>
          {meta && <span className="up-admin__meta">{meta}</span>}
        </div>
        <span className={`up-admin__state${item.active ? '' : ' up-admin__state--inactive'}`}>
          {item.active ? text.active : text.inactive}
        </span>
      </div>
      {mode === 'edit' && renderEdit(() => setMode('view'))}
      {mode === 'confirm' && (
        <div className="up-admin__confirm">
          <p>¿Dar de baja «{item.name}»? Dejará de ofrecerse para lo nuevo, pero lo que ya lo usa lo conserva.</p>
          <div className="up-admin__actions">
            <Button variant="danger" loading={sending} onClick={() => void setActive(false)}>Sí, dar de baja</Button>
            <Button variant="secondary" disabled={sending} onClick={() => { setMode('view'); setError(undefined) }}>Cancelar</Button>
          </div>
        </div>
      )}
      {error && <Alert message={error} />}
      {mode === 'view' && (
        <div className="up-admin__actions">
          <Button variant="secondary" aria-label={`Editar ${item.name}`} onClick={() => { setMode('edit'); setError(undefined) }}>Editar</Button>
          {item.active
            ? <Button variant="secondary" aria-label={`Dar de baja ${item.name}`} onClick={() => { setMode('confirm'); setError(undefined) }}>Dar de baja</Button>
            : <Button variant="secondary" aria-label={`Reactivar ${item.name}`} loading={sending} onClick={() => void setActive(true)}>Reactivar</Button>}
        </div>
      )}
    </li>
  )
}
