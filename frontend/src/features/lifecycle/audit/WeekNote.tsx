import type { GroupBy } from './auditApi'

export function WeekNote({ groupBy }: { groupBy: GroupBy }) {
  if (groupBy !== 'WEEK') return null
  return <p className="up-admin__meta">La primera y la última semana solo cuentan los días pedidos.</p>
}
