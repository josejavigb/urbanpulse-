import { useState } from 'react'
import { BarTable } from '../../../ui/BarTable'
import { SelectField } from '../../../ui/SelectField'
import { auditActions } from '../../identity/admin/adminMessages'
import type { ActivityItem, GroupBy } from './auditApi'
import { countCell } from './auditCells'
import { periodLabel } from './auditPeriod'
import { IndicatorCard } from './IndicatorCard'
import type { useAuditItems } from './useAuditItems'
import { WeekNote } from './WeekNote'

const actionLabel = (type: string) => auditActions[type] ?? type

type Props = { list: ReturnType<typeof useAuditItems<ActivityItem>>; groupBy: GroupBy }

// Acción por acción: el servicio no da el total de todas, y sumarlo aquí sería calcular
export function ActivityCard({ list, groupBy }: Props) {
  const [chosen, setChosen] = useState('')
  const items = list.items ?? []
  const types = [...new Set(items.map(item => item.type))]
  const type = types.includes(chosen) ? chosen : (types[0] ?? '')
  const weekly = groupBy === 'WEEK'
  return (
    <IndicatorCard title="Actividad" list={list}>
      <SelectField label="Acción" value={type} onChange={setChosen}
        options={types.map(value => ({ value, label: actionLabel(value) }))} />
      <BarTable limited caption={`${actionLabel(type)}, por ${weekly ? 'semana' : 'día'}`} rowHeading={weekly ? 'Semana' : 'Día'}
        columns={[{ label: 'Acciones' }]}
        rows={items.filter(item => item.type === type).map(item => (
          { id: item.periodStart, label: periodLabel(item.periodStart, groupBy), cells: [countCell(item.count)] }
        ))} />
      <p className="up-admin__meta">{weekly ? 'Las semanas sin acciones no aparecen.' : 'Los días sin acciones no aparecen.'}</p>
      <WeekNote groupBy={groupBy} />
    </IndicatorCard>
  )
}
