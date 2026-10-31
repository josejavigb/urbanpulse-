import { Page } from '../../../app/Page'
import { EmailPreferenceToggle } from './EmailPreferenceToggle'
import { NotificationList } from './NotificationList'

/** Avisos (RF14, spec frontend/003): la pantalla de /notifications, para todos los roles; al final, el correo. */
export function NotificationsPage() {
  return (
    <Page title="Avisos">
      <NotificationList />
      <EmailPreferenceToggle />
    </Page>
  )
}
