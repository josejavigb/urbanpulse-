import { useId } from 'react'
import type { ReactNode } from 'react'
import { Card } from '../../../ui/Card'
import { indicatorErrors } from './auditMessages'
import { AuditState } from './AuditState'

type Props = {
  title: string
  list: { items: unknown[] | undefined; error: unknown; retry: () => void }
  children: ReactNode
}

/** La tarjeta de un indicador, con su propio estado: si falla, las demás siguen. */
export function IndicatorCard({ title, list, children }: Props) {
  const titleId = useId()
  return (
    <Card className="up-audit__card" aria-labelledby={titleId}>
      <h2 id={titleId}>{title}</h2>
      <AuditState items={list.items} error={list.error} empty="No hay datos en este periodo." onRetry={list.retry}
        errors={indicatorErrors} />
      {list.items && list.items.length > 0 ? children : null}
    </Card>
  )
}
