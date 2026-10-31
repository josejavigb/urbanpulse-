import { Page } from '../../../app/Page'
import { NotificationList } from './NotificationList'

/** Avisos (RF14, spec frontend/003): la pantalla de /notifications, para todos los roles. */
export function NotificationsPage() {
  return (
    <Page title="Avisos">
      <NotificationList />
    </Page>
  )
}
