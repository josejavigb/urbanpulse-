import { Link } from 'react-router'
import { Page } from '../../../app/Page'
import { Card } from '../../../ui/Card'
import './admin.css'

const sections = [
  { to: '/admin/departments', title: 'Departamentos', detail: 'Crear, renombrar, dar de baja y reactivar.' },
  { to: '/admin/categories', title: 'Categorías', detail: 'Crear, cambiar su nombre o su departamento, dar de baja y reactivar.' },
  { to: '/admin/staff', title: 'Cuentas de personal', detail: 'Dar de alta operadores, técnicos y auditores, y ver todo el personal.' },
  { to: '/admin/technicians', title: 'Técnicos', detail: 'Los departamentos de cada técnico.' },
  { to: '/admin/teams', title: 'Equipos', detail: 'Los técnicos de cada departamento que trabajan juntos.' },
  { to: '/audit-logs', title: 'Auditoría', detail: 'Quién ha hecho cada cambio y cuándo.' },
  { to: '/audit-panel', title: 'Panel de auditoría', detail: 'La historia de cada incidencia y los indicadores de trabajo, según el servicio de auditoría.' },
  { to: '/admin/priority-suggestions', title: 'Prioridad sugerida', detail: 'La prioridad que se propone para las incidencias de cada categoría.' },
  { to: '/admin/auto-close-deadlines', title: 'Plazo de cierre', detail: 'Los días que espera una incidencia resuelta antes de cerrarse sola, por categoría.' },
]

/**
 * El inicio del administrador (spec frontend/008, criterio 1): accesos a sus pantallas, a Cuentas de personal
 * (spec frontend/017), a Técnicos (spec frontend/016), a Equipos (spec frontend/020), a Prioridad sugerida (spec
 * lifecycle/012), a Plazo de cierre (spec lifecycle/017) y al Panel de auditoría (spec frontend/021).
 */
export function AdminHomePage() {
  return (
    <Page title="Administración">
      <ul className="up-admin__sections">
        {sections.map(section => (
          <li key={section.to}>
            <Link to={section.to} className="up-admin__section">
              <Card>
                <h2>{section.title}</h2>
                <p>{section.detail}</p>
              </Card>
            </Link>
          </li>
        ))}
      </ul>
    </Page>
  )
}
