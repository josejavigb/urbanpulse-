import { ApiError } from '../../../api/client'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { errorMessage } from './detailApi'

export function ListStatus({ loading, error, empty, cursor, label, retry, more }: {
  loading: boolean; error: unknown; empty: boolean; cursor?: string; label: string
  retry: () => void; more: () => void
}) {
  return <>
    <div aria-live="polite">
      {loading && <p role="status">Cargando {label}…</p>}
      {!loading && !error && empty && <p>No hay {label}.</p>}
      {error ? <Alert message={errorMessage(error)}><Button variant="secondary" onClick={retry}>
        {error instanceof ApiError && error.code === 'INVALID_PAGE_TOKEN' ? 'Volver a cargar' : `Reintentar ${label}`}
      </Button></Alert> : null}
    </div>
    {cursor && !error && <Button variant="secondary" disabled={loading} onClick={more}>Cargar más {label}</Button>}
  </>
}
