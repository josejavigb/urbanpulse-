import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { ApiError } from '../../../api/client'
import { checkUpload, uploadAttachment } from './attachmentUpload'
import { ALLOWED_ATTACHMENT_TYPES, detailApi } from './detailApi'

/** Confirmaciones locales de un ciclo, no una transacción ni una garantía de idempotencia. */
export function useInterventionDraft(incidentId: number, userId: number, allowed: boolean, onChanged: () => void) {
  const [text, setText] = useState('')
  const [file, setFile] = useState<File>()
  const [commentSaved, setCommentSaved] = useState(false)
  const [busy, setBusy] = useState(false)
  const [validation, setValidation] = useState<string>()
  const [error, setError] = useState<unknown>()
  const [message, setMessage] = useState<string>()
  const [uncertain, setUncertain] = useState(false)
  const [pending, setPending] = useState(false)
  const sending = useRef(false)
  const mounted = useRef(false)
  const key = `${incidentId}:${userId}`
  const live = useRef({ key, allowed, onChanged })
  useLayoutEffect(() => { live.current = { key, allowed, onChanged } }, [key, allowed, onChanged])
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  function changeText(value: string) {
    if (sending.current || commentSaved) return
    setText(value); setValidation(undefined); setError(undefined)
  }
  function changeFile(value?: File) {
    if (sending.current) return
    setFile(value); setValidation(undefined); setError(undefined); setPending(false)
    if (!value) setCommentSaved(false)
  }
  function discard() {
    if (sending.current) return
    setText(''); setFile(undefined); setCommentSaved(false); setError(undefined); setValidation(undefined); setUncertain(false); setPending(false)
    setMessage('Borrador descartado. Lo ya guardado se conserva.')
  }
  async function save() {
    if (sending.current || !live.current.allowed) return
    setValidation(undefined); setError(undefined); setUncertain(false); setPending(false)
    if (!text.trim() && !file) { setValidation('Añade un comentario o un archivo.'); return }
    if (text.length > 2000) { setValidation('El comentario no puede superar 2000 caracteres.'); return }
    if (file && (!ALLOWED_ATTACHMENT_TYPES.includes(file.type) || !file.size || file.size > 20 * 1024 * 1024)) {
      setValidation('Elige un JPEG, PNG o MP4 con contenido y de hasta 20 MB.'); return
    }
    const ownContext = () => mounted.current && live.current.key === key
    sending.current = true; setBusy(true); setMessage(undefined)
    let changed = false
    let denied = false
    let uploading = false
    try {
      if (text.trim() && !commentSaved) {
        await detailApi.comment(incidentId, text.trim())
        if (!ownContext()) return
        changed = true; setCommentSaved(true); setText('')
        if (file) setMessage('Comentario guardado. La evidencia sigue pendiente.')
      }
      if (!ownContext()) return
      if (file) {
        if (!live.current.allowed) return
        uploading = true
        const result = await uploadAttachment(incidentId, file)
        if (!ownContext()) return
        // Se conserva el archivo para comprobarlo o reenviarlo con la misma clave
        if (result.kind === 'pending') { setPending(true); return }
        changed = true; setFile(undefined)
      }
      setCommentSaved(false)
      setMessage('Intervención guardada. El trabajo sigue en curso.')
    } catch (failure) {
      if (!ownContext()) return
      setError(failure)
      // Con su clave, repetir la evidencia no la duplica: solo el comentario puede quedar sin confirmar (spec frontend/024).
      setUncertain(!uploading && (!(failure instanceof ApiError) || failure.status === 0 || failure.status >= 500))
      denied = failure instanceof ApiError && [401, 403, 404].includes(failure.status)
    } finally {
      sending.current = false
      if (ownContext()) {
        setBusy(false)
        if (changed || denied) live.current.onChanged()
      }
    }
  }
  /** Comprueba cómo terminó una evidencia pendiente (202), sin reenviarla. */
  async function check() {
    if (sending.current || !file) return
    const ownContext = () => mounted.current && live.current.key === key
    sending.current = true; setBusy(true); setError(undefined); setMessage(undefined)
    try {
      const result = await checkUpload(incidentId, file)
      if (!ownContext() || result.kind === 'pending') return
      setPending(false); setFile(undefined); setCommentSaved(false)
      setMessage('Archivo añadido.')
      live.current.onChanged()
    } catch (failure) {
      if (!ownContext()) return
      setError(failure)
      if (failure instanceof ApiError && failure.status > 0 && failure.status < 500) setPending(false)
    } finally {
      sending.current = false
      if (ownContext()) setBusy(false)
    }
  }
  return { text, file, commentSaved, busy, validation, error, message, uncertain, pending,
    hasDraft: !!text.length || !!file, changeText, changeFile, discard, save, check }
}
