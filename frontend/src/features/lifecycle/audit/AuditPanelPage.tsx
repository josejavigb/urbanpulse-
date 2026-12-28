import { Link } from 'react-router'
import { Page } from '../../../app/Page'
import { useSession } from '../../../session/context'
import '../../identity/admin/admin.css'
import { AuditHistory } from './AuditHistory'

export function AuditPanelPage() {
  const { user } = useSession()
  const auditor = user?.role === 'AUDITOR'
  return (
    <Page title="Panel de auditoría" back={!auditor}>
      {auditor && <div><span className="up-admin__tag">Solo lectura</span></div>}
      {/* Las clases de Alert sin su role: el aviso no cambia y no hay que anunciarlo */}
      <p className="up-alert up-alert--info">
        Solo cuenta lo que ha recibido el servicio de auditoría, que puede ir unos segundos por detrás. Lo anterior está en{' '}
        <Link to="/audit-logs">Auditoría</Link>.
      </p>
      <AuditHistory />
    </Page>
  )
}
