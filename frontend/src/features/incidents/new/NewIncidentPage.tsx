import { useEffect, useId, useRef, useState } from 'react'
import type { ChangeEvent, FormEvent } from 'react'
import { useNavigate } from 'react-router'
import { Page } from '../../../app/Page'
import { ApiError } from '../../../api/client'
import { messageForError } from '../../../lib/errors'
import { Alert } from '../../../ui/Alert'
import { Button } from '../../../ui/Button'
import { SelectField } from '../../../ui/SelectField'
import { TextField } from '../../../ui/TextField'
import { uploadAttachment } from '../detail/attachmentUpload'
import { detailApi, errorMessage } from '../detail/detailApi'
import type { Category } from '../detail/detailApi'
import { checkFile, EMPTY_LOCATION, fieldOf, INVALID_CATEGORY_TEXT, LATITUDE_ID, MAX_ATTACHMENTS, newIncidentApi, SERVER_FIELD_TEXTS, toRequest, TOO_MANY_FILES, validateForm } from './newIncidentApi'
import type { FormErrors, NewIncidentForm } from './newIncidentApi'
import { LocationPicker } from './LocationPicker'
import './new.css'

/** Nueva incidencia (RF03–RF05, spec frontend/006). Campos, validación, alta y subida de archivos. */
export function NewIncidentPage() {
  const [form, setForm] = useState<NewIncidentForm>({ title: '', categoryId: '', description: '', location: EMPTY_LOCATION })
  const [errors, setErrors] = useState<FormErrors>({})
  const [categories, setCategories] = useState<Category[]>([])
  const [categoriesFailed, setCategoriesFailed] = useState(false)
  const [files, setFiles] = useState<File[]>([])
  const [rejected, setRejected] = useState<{ name: string; reason: string }[]>([])
  // 'editing' → 'sending' (alta y subidas) → 'done' (alta hecha, pero alguna subida falló o sigue pendiente)
  const [phase, setPhase] = useState<'editing' | 'sending' | 'done'>('editing')
  const [progress, setProgress] = useState<{ current: number; total: number }>()
  const [createdId, setCreatedId] = useState<number>()
  const [failedUploads, setFailedUploads] = useState<{ name: string; reason: string }[]>([])
  const [pendingUploads, setPendingUploads] = useState<string[]>([])
  const [submitError, setSubmitError] = useState<unknown>()
  const sending = useRef(false)
  const navigate = useNavigate()
  const fileInputId = useId()
  const fileHelpId = useId()

  // Las categorías se piden al montar (y otra vez si el servidor rechaza la elegida). Si fallan, se puede enviar sin categoría.
  function loadCategories(signal?: AbortSignal) {
    return detailApi.categories(signal)
      .then(list => { setCategories(list); return list })
      .catch(() => { if (!signal?.aborted) setCategoriesFailed(true); return undefined })
  }

  useEffect(() => {
    const request = new AbortController()
    loadCategories(request.signal)
    return () => request.abort()
  }, [])

  const options = categories.flatMap(({ id, name }) => id == null || name == null ? [] : [{ value: String(id), label: name }])

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (sending.current) return
    const found = validateForm(form)
    setErrors(found)
    if (Object.keys(found).length > 0) return
    sending.current = true
    setSubmitError(undefined)
    setPhase('sending')
    let id: number
    try {
      id = (await newIncidentApi.create(toRequest(form))).id
    } catch (error) {
      sending.current = false
      setPhase('editing')
      if (error instanceof ApiError && error.code === 'VALIDATION_ERROR' && error.errors.length > 0) {
        // De errors[] solo se usa el campo; los textos son nuestros
        const fromServer: FormErrors = {}
        let unplaced = false
        for (const violation of error.errors) {
          const field = fieldOf(violation.field)
          if (field) fromServer[field] = SERVER_FIELD_TEXTS[field]
          else unplaced = true
        }
        setErrors(fromServer)
        setSubmitError(unplaced ? error : undefined)
      } else if (error instanceof ApiError && error.code === 'INVALID_CATEGORY') {
        setErrors({ categoryId: INVALID_CATEGORY_TEXT })
        setSubmitError(undefined)
        // Si la categoría elegida ya no viene en la lista nueva, vuelve a "Sin categoría"
        const sentCategory = form.categoryId
        const list = await loadCategories()
        // Con el estado actual, por si mientras tanto se ha elegido otra categoría
        setForm(current => current.categoryId === sentCategory && list && !list.some(category => String(category.id) === sentCategory)
          ? { ...current, categoryId: '' }
          : current)
      } else {
        setSubmitError(error)
      }
      return
    }
    // Las subidas van de una en una; si una falla se anota y se sigue con la siguiente
    const failed: { name: string; reason: string }[] = []
    const pending: string[] = []
    for (const [index, file] of files.entries()) {
      setProgress({ current: index + 1, total: files.length })
      try {
        if ((await uploadAttachment(id, file)).kind === 'pending') pending.push(file.name)
      } catch (error) {
        failed.push({ name: file.name, reason: errorMessage(error).title })
      }
    }
    if (failed.length === 0 && pending.length === 0) {
      navigate(`/incidents/${id}`, { replace: true })
      return
    }
    setProgress(undefined)
    setCreatedId(id)
    setFailedUploads(failed)
    setPendingUploads(pending)
    setPhase('done')
  }

  // Se queda con los archivos válidos (hasta 5) y anota el motivo de cada rechazo
  function addFiles(event: ChangeEvent<HTMLInputElement>) {
    const chosen = Array.from(event.target.files ?? [])
    const accepted = [...files]
    const refused: { name: string; reason: string }[] = []
    for (const file of chosen) {
      const reason = accepted.length >= MAX_ATTACHMENTS ? TOO_MANY_FILES : checkFile(file)
      if (reason) refused.push({ name: file.name, reason })
      else accepted.push(file)
    }
    setFiles(accepted)
    setRejected(refused)
    event.target.value = ''
  }

  return (
    <Page title="Nueva incidencia" back>
      <form className="up-new" noValidate onSubmit={submit}>
        <fieldset className="up-new__group" disabled={phase !== 'editing'}>
        {submitError !== undefined && <Alert message={messageForError(submitError)} />}
        {categoriesFailed && <Alert tone="info" message={{ title: 'No se han podido cargar las categorías.', detail: 'Puedes enviarla sin categoría.' }} />}
        <TextField label="Título" value={form.title} error={errors.title} autoComplete="off"
          onChange={title => setForm(current => ({ ...current, title }))} />
        <SelectField label="Categoría" value={form.categoryId} options={options} placeholder="Sin categoría" error={errors.categoryId}
          onChange={categoryId => setForm(current => ({ ...current, categoryId }))} />
        <TextField label="Descripción" multiline value={form.description} error={errors.description}
          onChange={description => setForm(current => ({ ...current, description }))} />
        <fieldset className="up-new__location" aria-describedby={errors.location ? `${LATITUDE_ID}-error` : undefined}>
          <legend>Ubicación</legend>
          <LocationPicker value={form.location} onChange={location => setForm(current => ({ ...current, location }))}
            error={errors.location} latitudeError={errors.latitude} longitudeError={errors.longitude} />
        </fieldset>
        <div className="up-new__files">
          <input id={fileInputId} type="file" multiple accept="image/jpeg,image/png,video/mp4" className="up-new__file-input"
            aria-describedby={fileHelpId} onChange={addFiles} />
          <label htmlFor={fileInputId} className="up-new__file-button">Añadir foto o vídeo</label>
          <p id={fileHelpId} className="up-new__origin">JPG, PNG o MP4 · máximo 20 MB</p>
          {rejected.length > 0 && (
            <div role="alert" className="up-new__rejected">
              <p>No se han añadido:</p>
              <ul>{rejected.map((item, index) => <li key={index}>{item.name}: {item.reason}</li>)}</ul>
            </div>
          )}
          {files.length > 0 && (
            <ul aria-label="Archivos elegidos" className="up-new__file-list">
              {files.map((file, index) => (
                <li key={index}>
                  <span>{file.name}</span>
                  <Button variant="secondary" aria-label={`Quitar ${file.name}`}
                    onClick={() => setFiles(current => current.filter((_, position) => position !== index))}>Quitar</Button>
                </li>
              ))}
            </ul>
          )}
        </div>
        {phase !== 'done' && <Button type="submit" block loading={phase === 'sending'}>Enviar incidencia</Button>}
        </fieldset>
        {progress && <p role="status">Subiendo {progress.current} de {progress.total}…</p>}
        {phase === 'done' && (
          <>
            <Alert tone={failedUploads.length > 0 ? 'error' : 'info'} message={{ title: 'Incidencia creada.', detail: [
              failedUploads.length > 0 && `No se han podido subir: ${failedUploads.map(item => `${item.name} (${item.reason})`).join(', ')}.`,
              pendingUploads.length > 0 && `${pendingUploads.map(name => `${name} (pendiente de confirmar)`).join(', ')}.`,
            ].filter(Boolean).join(' ') }} />
            <Button block onClick={() => navigate(`/incidents/${createdId}`)}>Ver la incidencia</Button>
          </>
        )}
      </form>
    </Page>
  )
}
