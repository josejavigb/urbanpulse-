import { useSearchParams } from 'react-router'
import { ApiError } from '../../../api/client'
import { ActivityCard } from './ActivityCard'
import { activityPath, reopenedRejectedPath, staffActivityPath, stateDurationsPath } from './auditApi'
import type { ActivityItem, ReopenedRejectedItem, StaffActivity, StateDurationItem } from './auditApi'
import { lastThirtyDays } from './auditPeriod'
import { PeriodFilters } from './PeriodFilters'
import type { PeriodValues } from './PeriodFilters'
import { ReopenedRejectedCard } from './ReopenedRejectedCard'
import { StaffActivityCard } from './StaffActivityCard'
import { StateDurationsCard } from './StateDurationsCard'
import { useAuditItems } from './useAuditItems'

// Sin fecha en la URL, la inicial; una fecha vacía se deja así, y el servicio dice que falta
function appliedOf(params: URLSearchParams): PeriodValues {
  const initial = lastThirtyDays()
  return {
    from: params.get('from') ?? initial.from,
    to: params.get('to') ?? initial.to,
    groupBy: params.get('groupBy') === 'DAY' ? 'DAY' : 'WEEK',
  }
}

const isInvalidPeriod = ({ error }: { error: unknown }) => error instanceof ApiError && error.code === 'VALIDATION_ERROR'

export function AuditIndicators() {
  const [params, setParams] = useSearchParams()
  const applied = appliedOf(params)
  const { groupBy } = applied
  // Las peticiones se hacen aquí porque el error del periodo es de las cuatro y se explica una sola vez
  const activity = useAuditItems<ActivityItem>(activityPath(applied, groupBy))
  const durations = useAuditItems<StateDurationItem>(stateDurationsPath(applied))
  const staff = useAuditItems<StaffActivity>(staffActivityPath(applied))
  const reopened = useAuditItems<ReopenedRejectedItem>(reopenedRejectedPath(applied, groupBy))
  const lists = [activity, durations, staff, reopened]
  const invalid = lists.some(isInvalidPeriod)

  // Cambiar el periodo no añade historial; aplicar el mismo vuelve a pedir los cuatro
  function apply(next: PeriodValues) {
    if (JSON.stringify(next) === JSON.stringify(applied)) lists.forEach(list => list.retry())
    else setParams({ view: 'indicators', ...next }, { replace: true })
  }

  return (
    <>
      <PeriodFilters applied={applied} invalid={invalid} onApply={apply} />
      {!invalid && (
        <div className="up-audit__cards">
          <ActivityCard list={activity} groupBy={groupBy} />
          <StateDurationsCard list={durations} />
          <StaffActivityCard list={staff} />
          <ReopenedRejectedCard list={reopened} groupBy={groupBy} />
        </div>
      )}
    </>
  )
}
