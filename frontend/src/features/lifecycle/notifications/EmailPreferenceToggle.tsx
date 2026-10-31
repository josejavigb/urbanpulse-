import { useEffect, useId, useState } from 'react'
import { ApiError } from '../../../api/client'
import { messageFor } from '../../../lib/errors'
import type { UserMessage } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { Card } from '../../../ui/Card'
import { fetchEmailPreference, updateEmailPreference } from './notificationsApi'
import './notifications.css'

function messageOf(error: unknown): UserMessage {
  return messageFor(error instanceof ApiError ? error.code : 'REQUEST_FAILED')
}

/**
 * "Recibir también por correo" (RF14, ADR-0013, spec frontend/003, decisión 6): se lee al abrir y se guarda al
 * cambiarlo. Mientras carga o se envía, está deshabilitado; si el PUT falla, vuelve a su valor.
 */
export function EmailPreferenceToggle() {
  const [enabled, setEnabled] = useState<boolean | null>(null)
  const [loadError, setLoadError] = useState<UserMessage | null>(null)
  const [error, setError] = useState<UserMessage | null>(null)
  const [sending, setSending] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const errorId = useId()

  useEffect(() => {
    let active = true
    fetchEmailPreference()
      .then(preference => { if (active) setEnabled(preference.emailEnabled ?? false) })
      .catch((caught: unknown) => { if (active) setLoadError(messageOf(caught)) })
    return () => { active = false }
  }, [attempt])

  function retry() {
    setLoadError(null)
    setAttempt(value => value + 1)
  }

  async function change(next: boolean) {
    const previous = enabled
    setEnabled(next)
    setSending(true)
    setError(null)
    try {
      const saved = await updateEmailPreference(next)
      setEnabled(saved.emailEnabled ?? next)
    } catch (caught) {
      setEnabled(previous)
      setError(messageOf(caught))
    } finally {
      setSending(false)
    }
  }

  return (
    <Card className="up-email-preference">
      {loadError ? null : (
        <label className="up-email-preference__switch">
          <input
            type="checkbox"
            role="switch"
            checked={enabled ?? false}
            disabled={enabled === null || sending}
            aria-busy={enabled === null || undefined}
            aria-describedby={error ? errorId : undefined}
            onChange={event => change(event.target.checked)}
          />
          <span>Recibir también por correo</span>
        </label>
      )}
      <div aria-live="polite">
        {enabled === null && !loadError ? <p className="up-notices__hint">Cargando…</p> : null}
      </div>
      {loadError ? <Alert message={loadError} /> : null}
      {loadError ? <Button variant="secondary" onClick={retry}>Reintentar</Button> : null}
      {error ? <div id={errorId}><Alert message={error} /></div> : null}
    </Card>
  )
}
