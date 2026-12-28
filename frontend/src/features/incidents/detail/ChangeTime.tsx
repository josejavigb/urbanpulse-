import { exactDateTime, relativeTime } from '../../../lib/format'

export function ChangeTime({ instant }: { instant: string }) {
  return <time dateTime={instant}>{relativeTime(instant)} · {exactDateTime(instant)}</time>
}
