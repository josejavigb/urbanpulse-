import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../../api/client'
import { messageFor } from '../../lib/errors'
import type { UserMessage } from '../../lib/errors'
import { useSession } from '../../session/context'
import { Alert } from '../../ui/Alert'
import { Button } from '../../ui/Button'
import { Card } from '../../ui/Card'
import { TextField } from '../../ui/TextField'
import { AuthLayout } from './AuthLayout'

type Field = 'fullName' | 'email' | 'password'
type FieldErrors = Partial<Record<Field, string>>

// Los textos son nuestros: de errors[] solo se usa el campo, nunca el mensaje del servidor (ADR-0008)
const fieldMessages: Record<Field, string> = {
  fullName: 'Escribe tu nombre (hasta 100 caracteres).',
  email: 'Escribe un correo válido.',
  password: 'La contraseña necesita entre 8 y 72 caracteres (las tildes y la ñ cuentan doble).',
}
// BCrypt no admite más de 72 bytes (RegisterRequest del backend)
const MIN_PASSWORD = 8
const MAX_PASSWORD_BYTES = 72

function validate(fullName: string, email: string, password: string): FieldErrors {
  return {
    fullName: fullName.trim() ? undefined : fieldMessages.fullName,
    email: /^[^\s@]+@[^\s@]+$/.test(email.trim()) ? undefined : fieldMessages.email,
    password: password.length >= MIN_PASSWORD && new TextEncoder().encode(password).length <= MAX_PASSWORD_BYTES
      ? undefined : fieldMessages.password,
  }
}

/** Crear cuenta (RF01, spec frontend/001): siempre de ciudadano. Después entra, y AnonymousOnly lo lleva a sus incidencias. */
export function RegisterPage() {
  const { register } = useSession()
  const [fullName, setFullName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [error, setError] = useState<UserMessage | null>(null)
  const [sending, setSending] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors = validate(fullName, email, password)
    setFieldErrors(errors)
    setError(null)
    if (Object.values(errors).some(Boolean)) return
    setSending(true)
    try {
      await register(fullName.trim(), email.trim(), password)
    } catch (failure) {
      setSending(false)
      if (failure instanceof ApiError && failure.code === 'EMAIL_ALREADY_REGISTERED') {
        setFieldErrors({ email: messageFor(failure.code).title })
      } else if (failure instanceof ApiError && failure.code === 'VALIDATION_ERROR' && failure.errors.length > 0) {
        const fromServer: FieldErrors = {}
        for (const violation of failure.errors) {
          if (violation.field && violation.field in fieldMessages) fromServer[violation.field as Field] = fieldMessages[violation.field as Field]
        }
        setFieldErrors(fromServer)
        if (Object.keys(fromServer).length === 0) setError(messageFor(failure.code))
      } else {
        setError(messageFor(failure instanceof ApiError ? failure.code : 'REQUEST_FAILED'))
      }
    }
  }

  return (
    <AuthLayout footer={<>¿Ya tienes cuenta? <Link to="/login">Entrar</Link></>}>
      <Card>
        <form className="up-auth__form" onSubmit={submit} noValidate>
          <h1 className="up-auth__title">Crear cuenta</h1>
          <p className="up-auth__hint">Las cuentas nuevas son de ciudadano. Con ella puedes comunicar incidencias y seguirlas.</p>
          {error ? <Alert message={error} /> : null}
          <TextField label="Nombre" autoComplete="name" maxLength={100} value={fullName} onChange={setFullName}
            error={fieldErrors.fullName} />
          <TextField label="Correo electrónico" type="email" autoComplete="email" maxLength={254} value={email}
            onChange={setEmail} error={fieldErrors.email} />
          <TextField label="Contraseña" type="password" autoComplete="new-password" value={password}
            onChange={setPassword} error={fieldErrors.password} />
          <Button type="submit" block loading={sending}>Crear cuenta</Button>
        </form>
      </Card>
    </AuthLayout>
  )
}
