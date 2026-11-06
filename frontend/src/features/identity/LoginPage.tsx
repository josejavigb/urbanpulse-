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

type FieldErrors = { email?: string; password?: string }

/** Entrar (RF01, spec frontend/001). Al entrar, AnonymousOnly lleva a la ruta que se pedía o al inicio del rol. */
export function LoginPage() {
  const { login, notice } = useSession()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [error, setError] = useState<UserMessage | null>(null)
  const [sending, setSending] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const errors: FieldErrors = {
      email: email.trim() ? undefined : 'Escribe tu correo.',
      password: password ? undefined : 'Escribe tu contraseña.',
    }
    setFieldErrors(errors)
    setError(null)
    if (errors.email || errors.password) return
    setSending(true)
    try {
      await login(email.trim(), password)
    } catch (failure) {
      setError(messageFor(failure instanceof ApiError ? failure.code : 'REQUEST_FAILED'))
      setSending(false)
    }
  }

  return (
    <AuthLayout footer={<>¿No tienes cuenta? <Link to="/register">Crear cuenta</Link></>}>
      <Card>
        <form className="up-auth__form" onSubmit={submit} noValidate>
          <h1 className="up-auth__title">Entrar</h1>
          {error ? <Alert message={error} /> : notice ? <Alert tone="info" message={notice} /> : null}
          <TextField label="Correo electrónico" type="email" autoComplete="email" value={email} onChange={setEmail}
            error={fieldErrors.email} />
          <TextField label="Contraseña" type="password" autoComplete="current-password" value={password}
            onChange={setPassword} error={fieldErrors.password} />
          <Button type="submit" block loading={sending}>Entrar</Button>
        </form>
      </Card>
    </AuthLayout>
  )
}
