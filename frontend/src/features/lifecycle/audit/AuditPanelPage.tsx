import { Link, useSearchParams } from 'react-router'
import { Page } from '../../../app/Page'
import { useSession } from '../../../session/context'
import '../../identity/admin/admin.css'
import { AuditHistory } from './AuditHistory'
import { AuditIndicators } from './AuditIndicators'
import './audit.css'

export function AuditPanelPage() {
  const { user } = useSession()
  const auditor = user?.role === 'AUDITOR'
  const [params] = useSearchParams()
  const indicators = params.get('view') === 'indicators'
  return (
    <Page title="Panel de auditoría" back={!auditor}>
      {auditor && <div><span className="up-admin__tag">Solo lectura</span></div>}
      {/* Las clases de Alert sin su role: el aviso no cambia y no hay que anunciarlo */}
      <p className="up-alert up-alert--info">
        Solo cuenta lo que ha recibido el servicio de auditoría, que puede ir unos segundos por detrás. Lo anterior está en{' '}
        <Link to="/audit-logs">Auditoría</Link>.
      </p>
      {/* Los enlaces no llevan los filtros de la parte que se deja */}
      <nav className="up-audit__parts" aria-label="Partes del panel">
        <Link to="/audit-panel" aria-current={indicators ? undefined : 'page'}>Historia</Link>
        <Link to="/audit-panel?view=indicators" aria-current={indicators ? 'page' : undefined}>Indicadores</Link>
      </nav>
      {indicators ? <AuditIndicators /> : <AuditHistory />}
    </Page>
  )
}
