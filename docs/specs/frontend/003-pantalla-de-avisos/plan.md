# Plan · 003 · Pantalla de avisos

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

- Ficheros: ninguno.
- Test que lo demuestra: ninguno (línea base).
- Comprobar que el frontend pasa lo que ejecuta el CI.
- Verificar: `npm ci && npm run lint && npm run build && npm test`.
- [x] Hecho: lint y build en verde; 23 ficheros y 190 tests (los de la base y los de la #131).

### 1. Llamadas a la API

- Ficheros: `notifications/notificationsApi.ts`, con los tipos generados:
  - `fetchNotifications(pageToken?)`: `GET /api/v1/notifications`, con `pageToken` solo si lo hay;
  - `markNotificationRead(id)`: `POST …/{id}:read`;
  - `fetchEmailPreference()` y `updateEmailPreference(emailEnabled)`.
- Test que lo demuestra: `notificationsApi.test.ts` (MSW).
  - Cada llamada va a su ruta y con su método.
  - La primera página no envía `pageToken` y la siguiente sí.
  - El `PUT` envía `{ emailEnabled }`.
  - Un ProblemDetail llega como `ApiError` con su `code`.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 24 ficheros y 194 tests (4 nuevos).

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
  - "Cargar más" envía el `pageToken` y añade la página al final; sin cursor desaparece.
  - Vacío: "No tienes avisos".
  - Error al cargar: el texto por `code` en `role="alert"`, y "Reintentar" vuelve a pedir.
  - Error al pedir más: se conserva la lista.
  - Un `code` desconocido da el texto genérico.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 25 ficheros y 200 tests (6 nuevos).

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
- [x] Hecho: 26 ficheros y 206 tests (6 nuevos). Los tests de navegación de la base siguen pasando: `/notifications` mantiene el título "Avisos".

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
  - Al activarlo envía `PUT { emailEnabled: true }` y queda activado.
  - Si el `PUT` falla (500 o 422), vuelve a desactivado y el error sale en `role="alert"`.
  - Si el `GET` falla, se ve el error y no hay interruptor.
  - El interruptor tiene su nombre accesible.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 27 ficheros y 213 tests (7 nuevos, con el que comprueba que el conmutador va después de la lista).

### 5. Documentación

- Ficheros:
  - `docs/specs/frontend/deuda-tecnica.md`: D-F2.
  - `CHANGELOG.md`: `[Unreleased]`, `Added`.
  - `frontend/README.md`: en "Estructura de `src/`", la pantalla de avisos.
  - Esta spec pasa a `implementada` y este plan queda con los pasos marcados.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: `npm run lint && npm run build && npm test`; `git diff --quiet origin/develop -- docs/api/openapi.json`.
- [x] Hecho

## Verificación final

- [x] `npm run lint && npm run build && npm test` en verde: 27 ficheros y 217 tests (190 en la rama de la #131).
- [x] `docs/api/openapi.json` sin cambios.
- [x] Subagente `spec-verifier` con la ruta de la spec: listo. Se corrigieron sus puntos menores (peso del aviso leído, "Cargando…" en lugar de "Enviando…", tests de carga y del `PUT` en curso, error enlazado al interruptor y sin texto fijo). `/code-review` del diff: se corrigieron el cursor rechazado ("Volver a cargar"), el error de "Cargar más" junto al botón, los avisos sin incidencia, "Cargando…" y "Reintentar" en el conmutador y los errores fuera de la región `polite`. Quedan como notas la lectura sin esperar `:read` (decisión 1) y la duplicación de `messageOf`, que es de `lib/` (base).
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (orden de la API, texto, fecha relativa, "Sin leer" con texto) → `NotificationList.test.tsx` › "lista los avisos en el orden de la API, con su texto, su fecha relativa y \"Sin leer\" en los no leídos (criterio 1)"
  - Criterio 2 (tocar un aviso: `:read` y navegar, aunque falle) → `NotificationsPage.test.tsx` › "al tocar un aviso lo marca como leído y va al detalle de su incidencia (criterio 2)" y "si :read responde %i, navega igualmente (criterio 2)"
  - Criterio 3 ("Cargar más" con el cursor hasta el final) → `NotificationList.test.tsx` › "\"Cargar más\" pide la página siguiente con el cursor, la añade al final y desaparece en la última (criterio 3)"; `notificationsApi.test.ts` › "la primera página no manda pageToken y la siguiente sí, con el token de la sesión"
  - Criterio 4 (vacío y error por `code`, en `aria-live`) → `NotificationList.test.tsx` › "sin avisos dice \"No tienes avisos\" (criterio 4)", "si falla la primera carga, muestra el error por su code y \"Reintentar\" vuelve a pedir (criterio 4)" y "si el cursor ya no vale (INVALID_PAGE_TOKEN), conserva la lista y ofrece volver a cargar desde el principio"
  - Criterio 5 (sin contador de no leídos) → `NotificationsPage.test.tsx` › "la campana de la barra inferior no lleva ningún número de no leídos (criterio 5)"
  - Criterio 6 (conmutador del correo con `GET`/`PUT` y vuelta atrás si falla) → `EmailPreferenceToggle.test.tsx` › "al activarlo manda PUT { emailEnabled: true } y queda activado" y "si el PUT responde %i, vuelve a su valor y muestra el error por su code"; `notificationsApi.test.ts` › "lee la preferencia del correo y la cambia con PUT { emailEnabled }"; `NotificationsPage.test.tsx` › "el conmutador del correo va al final, después de la lista (criterio 6)"
  - Criterio 7 (tests con MSW de todo lo anterior) → los cuatro ficheros de test anteriores
- [x] `workspace.dsl` y ADR: sin cambios de estructura; no aplica.

## ¿Qué haría fallar esto?

- Riesgo 1: un aviso no se puede abrir porque `:read` falla (la navegación no espera a `:read`) → se detecta con el criterio 2.
- Riesgo 2: un aviso se repite o se pierde al pedir más (se añade la página siguiente tal cual, con el cursor de la API) → se detecta con el test de "Cargar más" del criterio 3.
- Riesgo 3: el conmutador dice "activado" sin estarlo (si el `PUT` falla, vuelve a su valor) → se detecta con el criterio 6.
- Riesgo 4: un color escrito a mano → se detecta revisando `notifications.css`, que solo usa `--up-*`.

## Riesgos y notas

- **Depende de la #131** (`renderWithSession` y `features/lifecycle/`). La PR estuvo en borrador hasta que se fusionó.
- **D-F2:** sin contador de no leídos ni tiempo real; la lista se actualiza al abrir la pantalla.
