import type { HTMLAttributes } from 'react'
import './ui.css'

export function Card({ className, ...rest }: HTMLAttributes<HTMLElement>) {
  return <section className={['up-card', className ?? ''].filter(Boolean).join(' ')} {...rest} />
}
