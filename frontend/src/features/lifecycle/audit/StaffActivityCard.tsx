import { messageForError } from '../../../lib/errors'
import { roleLabels } from '../../../lib/labels'
import { Alert } from '../../../ui/Alert'
import { BarTable } from '../../../ui/BarTable'
import { Button } from '../../../ui/Button'
import type { StaffActivity } from './auditApi'
import { countCell } from './auditCells'
import { indicatorErrors } from './auditMessages'
import { IndicatorCard } from './IndicatorCard'
import type { useAuditItems } from './useAuditItems'

const personOf = ({ actorId, name, role }: StaffActivity) =>
  `${name ?? `Usuario ${actorId}`} · ${(roleLabels as Record<string, string>)[role] ?? role}`

export function StaffActivityCard({ list }: { list: ReturnType<typeof useAuditItems<StaffActivity>> }) {
  const { items, hasMore, loadMore, loadingMore, moreError } = list
  return (
    <IndicatorCard title="Actividad por persona" list={list}>
      <BarTable caption="Acciones de cada persona" rowHeading="Persona" columns={[{ label: 'Acciones' }]}
        rows={(items ?? []).map(item => ({ id: String(item.actorId), label: personOf(item), cells: [countCell(item.count)] }))} />
      {moreError ? <Alert message={messageForError(moreError, indicatorErrors)} /> : null}
      {hasMore && <Button variant="secondary" block loading={loadingMore} onClick={() => void loadMore()}>Cargar más</Button>}
    </IndicatorCard>
  )
}
