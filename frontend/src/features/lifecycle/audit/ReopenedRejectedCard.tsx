import { BarTable } from '../../../ui/BarTable'
import type { GroupBy, ReopenedRejectedItem } from './auditApi'
import { countCell } from './auditCells'
import { periodLabel } from './auditPeriod'
import { IndicatorCard } from './IndicatorCard'
import type { useAuditItems } from './useAuditItems'
import { WeekNote } from './WeekNote'

type Props = { list: ReturnType<typeof useAuditItems<ReopenedRejectedItem>>; groupBy: GroupBy }

export function ReopenedRejectedCard({ list, groupBy }: Props) {
  const weekly = groupBy === 'WEEK'
  return (
    <IndicatorCard title="Reabiertas y rechazadas" list={list}>
      <BarTable limited caption={`Reabiertas y rechazadas, por ${weekly ? 'semana' : 'día'}`} rowHeading={weekly ? 'Semana' : 'Día'}
        columns={[{ label: 'Reabiertas' }, { label: 'Rechazadas' }]}
        rows={(list.items ?? []).map(item => ({
          id: item.periodStart,
          label: periodLabel(item.periodStart, groupBy),
          cells: [countCell(item.reopened), countCell(item.rejected)],
        }))} />
      <p className="up-admin__meta">Cuenta acciones, no incidencias distintas.</p>
      <WeekNote groupBy={groupBy} />
    </IndicatorCard>
  )
}
