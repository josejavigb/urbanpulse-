import type { ReactNode } from 'react'
import type { UserMessage } from '../lib/errors'
import './ui.css'

type Props = { tone?: 'error' | 'info'; message: UserMessage; children?: ReactNode }

/** Un error o un resultado, anunciado al lector de pantalla: role="alert" (error) o "status" (info) ya son regiones aria-live. */
export function Alert({ tone = 'error', message, children }: Props) {
  return (
    <div className={`up-alert up-alert--${tone}`} role={tone === 'error' ? 'alert' : 'status'}>
      <span className="up-alert__title">{message.title}</span>
      {message.detail ? <> {message.detail}</> : null}
      {children}
    </div>
  )
}
