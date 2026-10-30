import type { ButtonHTMLAttributes } from 'react'
import './ui.css'

type Props = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: 'primary' | 'secondary' | 'danger'
  /** Mientras se envía: deshabilitado y con el texto "Enviando…" */
  loading?: boolean
  block?: boolean
}

export function Button({ variant = 'primary', loading = false, block = false, disabled, className, children, type = 'button', ...rest }: Props) {
  const classes = ['up-button', `up-button--${variant}`, block ? 'up-button--block' : '', className ?? ''].filter(Boolean).join(' ')
  return (
    <button type={type} className={classes} disabled={disabled || loading} aria-busy={loading || undefined} {...rest}>
      {loading ? 'Enviando…' : children}
    </button>
  )
}
