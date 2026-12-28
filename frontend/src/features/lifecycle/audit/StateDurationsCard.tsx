import { statusLabels } from '../../../lib/labels'
import { BarTable } from '../../../ui/BarTable'
import type { StateDurationItem } from './auditApi'
import { countCell, hoursCell } from './auditCells'
import { IndicatorCard } from './IndicatorCard'
import type { useAuditItems } from './useAuditItems'

export function StateDurationsCard({ list }: { list: ReturnType<typeof useAuditItems<StateDurationItem>> }) {
  return (
    <IndicatorCard title="Tiempo en cada estado" list={list}>
      <BarTable caption="Horas en cada estado" rowHeading="Estado"
        columns={[{ label: 'Mediana' }, { label: 'p90' }, { label: 'Periodos', withoutBar: true }]}
        rows={(list.items ?? []).map(item => ({
          id: item.status,
          label: (statusLabels as Record<string, string>)[item.status] ?? item.status,
          cells: [hoursCell(item.medianHours), hoursCell(item.p90Hours), countCell(item.sampleSize)],
        }))} />
      <p className="up-admin__meta">Nueve de cada diez periodos duran el p90 o menos. Solo cuentan los periodos terminados.</p>
    </IndicatorCard>
  )
}
