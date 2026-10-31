# Plan · frontend/003 · Pantalla de avisos

Spec: [spec.md](spec.md) · Issue: #130 (`Closes #130`) · Rama: `feature/frontend-notifications` (sale de `feature/frontend-staff-actions`, #131)

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el frontend pasando el lint, compilando y con los tests en verde. Todos los comandos se ejecutan desde `frontend/`.

Ficheros nuevos en `frontend/src/features/lifecycle/notifications/`:

- `notificationsApi.ts`: las llamadas a la API.
- `notificationMessages.ts`: los textos propios por `code`.
- `NotificationList.tsx`: la lista, con "Cargar más" y los estados.
- `EmailPreferenceToggle.tsx`: el conmutador del correo.
- `NotificationsPage.tsx`: la pantalla, dentro de `Page`.
- `notifications.css`: solo variables `--up-*`.

### 0. Línea base

- Comprobar que el frontend pasa lo que ejecuta el CI.
- Verificar: `npm ci && npm run lint && npm run build && npm test`.
- [ ] Hecho

### 1. Llamadas a la API

- Ficheros: `notifications/notificationsApi.ts`, con los tipos generados:
  - `fetchNotifications(pageToken?)`: `GET /api/v1/notifications`, con `pageToken` solo si lo hay;
  - `markNotificationRead(id)`: `POST …/{id}:read`;
  - `fetchEmailPreference()` y `updateEmailPreference(emailEnabled)`.
- Test que lo demuestra: `notificationsApi.test.ts` (MSW).
  - Cada llamada va a su ruta y con su método.
  - La primera página no manda `pageToken` y la siguiente sí.
  - El `PUT` manda `{ emailEnabled }`.
  - Un ProblemDetail llega como `ApiError` con su `code`.
- Verificar: `npm run lint && npm run build && npm test`.
- [ ] Hecho

### 2. Lista con paginación, vacío y error

- Ficheros:
  - `notifications/notificationMessages.ts`: `INVALID_PAGE_TOKEN`.
  - `notifications/NotificationList.tsx`:
    - pide la primera página al montarse;
    - una fila por aviso con el texto y `relativeTime(createdAt)`; sin leer, con "Sin leer", negrita, fondo tintado y punto relleno; leído, con punto hueco;
    - "Cargar más" mientras haya `nextPageToken`;
    - "Cargando avisos…", "No tienes avisos" y los errores por `code`, con "Reintentar" si falla la primera carga;
    - región `aria-live` siempre presente.
  - `notifications/notifications.css`.
- Test que lo demuestra (criterios 1, 3 y 4): `NotificationList.test.tsx` (MSW).
  - Orden de la API, texto, fecha relativa, y "Sin leer" solo en los no leídos.
  - "Cargar más" manda el `pageToken` y añade la página al final; sin cursor desaparece.
  - Vacío: "No tienes avisos".
  - Error al cargar: el texto por `code` en `role="alert"`, y "Reintentar" vuelve a pedir.
  - Error al pedir más: se conserva la lista.
  - Un `code` desconocido da el texto genérico.
- Verificar: `npm run lint && npm run build && npm test`.
- [ ] Hecho

### 3. Marcar como leído, navegar y la ruta `/notifications`

- Ficheros:
  - `notifications/NotificationList.tsx`: cada aviso es un `<Link to="/incidents/{incidentId}">` que, al tocarlo, pide `:read` sin esperar.
  - `notifications/NotificationsPage.tsx`: `<Page title="Avisos">` con la lista.
  - `frontend/src/app/routes.tsx`: `'/notifications': <NotificationsPage />` en lugar del hueco.
- Test que lo demuestra (criterios 2, 4 y 5): `NotificationsPage.test.tsx` (con `renderApp('/notifications', rol)`).
  - Al tocar un aviso se llama a `:read` con su id y la ruta pasa a `/incidents/{incidentId}`.
  - Si `:read` responde 404 o 500, se navega igualmente.
  - La pantalla se ve con `CITIZEN` y con `OPERATOR`, con el título "Avisos".
  - La campana de la barra inferior no lleva ningún número.
- Verificar: `npm run lint && npm run build && npm test`.
- [ ] Hecho

### 4. Conmutador "Recibir también por correo"

- Ficheros:
  - `notifications/EmailPreferenceToggle.tsx`: `Card` al final con `<input type="checkbox" role="switch">` y la etiqueta "Recibir también por correo".
    - Lee `GET` al montarse y queda deshabilitado mientras tanto.
    - Al cambiar hace `PUT`, también deshabilitado mientras se envía.
    - Si falla, vuelve a su valor y muestra el error por `code`.
    - Si no se puede leer, muestra el error en su lugar.
  - `notifications/NotificationsPage.tsx`: lo añade debajo de la lista.
- Test que lo demuestra (criterio 6): `EmailPreferenceToggle.test.tsx` (MSW).
  - Arranca con el valor de la API (`false` y `true`).
  - Al activarlo manda `PUT { emailEnabled: true }` y queda activado.
  - Si el `PUT` falla (500 o 422), vuelve a desactivado y el error sale en `role="alert"`.
  - Si el `GET` falla, se ve el error y no hay interruptor.
  - El interruptor tiene su nombre accesible.
- Verificar: `npm run lint && npm run build && npm test`.
- [ ] Hecho

### 5. Documentación

- Ficheros:
  - `docs/specs/frontend/deuda-tecnica.md`: D-F2.
  - `CHANGELOG.md`: `[Unreleased]`, `Added`.
  - `frontend/README.md`: en "Estructura de `src/`", la pantalla de avisos.
  - Esta spec pasa a `implementada` y este plan queda con los pasos marcados.
- Verificar: `npm run lint && npm run build && npm test`; `git diff --quiet origin/develop -- docs/api/openapi.json`.
- [ ] Hecho

## Verificación final

- [ ] `npm run lint && npm run build && npm test` en verde (número de tests frente a la línea base).
- [ ] `docs/api/openapi.json` sin cambios.
- [ ] Subagente `spec-verifier` con la ruta de la spec, y `/code-review` del diff.
- [ ] Cada criterio de aceptación tiene su test:

| # | Criterio | Tests |
|---|---|---|
| 1 | Orden de la API, texto, fecha relativa, "Sin leer" con texto | `NotificationList.test.tsx` |
| 2 | Tocar un aviso: `:read` y navegar, aunque falle | `NotificationsPage.test.tsx` |
| 3 | "Cargar más" con el cursor hasta el final | `NotificationList.test.tsx`, `notificationsApi.test.ts` |
| 4 | Vacío y error por `code`, en `aria-live` | `NotificationList.test.tsx` |
| 5 | Sin contador de no leídos | `NotificationsPage.test.tsx` |
| 6 | Conmutador del correo con `GET`/`PUT` y vuelta atrás si falla | `EmailPreferenceToggle.test.tsx`, `notificationsApi.test.ts` |
| 7 | Tests con MSW de todo lo anterior | Los cuatro ficheros de test |

## ¿Qué haría fallar esto?

- **Un aviso que no se puede abrir porque `:read` falla:** la navegación no espera a `:read` (criterio 2).
- **Un aviso repetido o perdido al pedir más:** se añade la página siguiente tal cual, con el cursor de la API.
- **El conmutador dice "activado" sin estarlo:** si el `PUT` falla, vuelve a su valor (criterio 6).
- **Un color escrito a mano:** `notifications.css` solo usa `--up-*`.

## Riesgos y notas

- **Depende de la #131** (`renderWithSession` y `features/lifecycle/`). La PR va en borrador hasta que se fusione.
- **D-F2:** sin contador de no leídos ni tiempo real; la lista se actualiza al abrir la pantalla.
