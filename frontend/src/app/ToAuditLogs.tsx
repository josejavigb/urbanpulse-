import { Navigate, useLocation } from 'react-router'

/**
 * La auditoría se mudó a /audit-logs, compartida con el auditor: los enlaces anteriores a /admin/audit-logs llevan allí
 * conservando su consulta y su ancla (spec frontend/019, criterio 4).
 */
export function ToAuditLogs() {
  const { search, hash } = useLocation()
  return <Navigate to={`/audit-logs${search}${hash}`} replace />
}
