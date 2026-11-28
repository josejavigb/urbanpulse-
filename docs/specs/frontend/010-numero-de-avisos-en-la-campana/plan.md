# Plan · 010 · Número de avisos sin leer en la campana

Spec: [spec.md](spec.md)

Empieza cuando el endpoint de la spec `lifecycle/009` esté en `develop`.

## Pasos

### 1. Tipos y cliente

- Ficheros: `frontend/src/api/generated/api.d.ts` (con `npm run generate:api`), `features/lifecycle/notifications/notificationsApi.ts` (`fetchUnreadCount()`).
- Test que lo demuestra: `notificationsApi.test.ts`: pide `GET /api/v1/notifications/unread-count` y devuelve `unreadCount`.
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/notifications/notificationsApi.test.ts`
- [x] Hecho

### 2. Proveedor del número

- Ficheros: `features/lifecycle/notifications/UnreadCountProvider.tsx` (contexto con `count` y `refresh()`; pide el número al montarse y al cambiar de ruta; si falla, conserva el último; se reinicia con el id del usuario).
- Test que lo demuestra: `UnreadCountProvider.test.tsx` con MSW: carga inicial, `refresh()` actualiza, un fallo conserva el último valor, con otro usuario no queda el número anterior, y si la respuesta de una petición anterior llega después de la de la última, se descarta.
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/notifications/UnreadCountProvider.test.tsx`
- [x] Hecho

### 3. El número en la campana

- Ficheros: `frontend/src/app/BottomNav.tsx` (número sobre "Avisos" con `aria-hidden`, "99+" a partir de 100, nombre accesible "Avisos, N sin leer"), `frontend/src/app/guards.tsx` (monta el proveedor junto a la navegación), `frontend/src/app/app.css` (estilo del número).
- Test que lo demuestra: `navigation.test.tsx`: 3 → "3" y "Avisos, 3 sin leer"; 0 → sin número; 134 → "99+" y "Avisos, 134 sin leer"; el enlace se alcanza con el teclado (Tab).
- Verificar: `cd frontend && npx vitest run src/app/navigation.test.tsx`
- [x] Hecho

### 4. Actualizar después de leer

- Ficheros: `features/lifecycle/notifications/NotificationList.tsx` (tras un `:read` correcto llama a `refresh()`).
- Test que lo demuestra: `NotificationList.test.tsx`: con MSW contando 3 → 2, abrir un aviso deja la campana en 2, abrir el mismo otra vez la deja en 2, si la petición del cambio de ruta responde después de la de `:read` la campana sigue en 2, y si `:read` falla no se pide otra vez.
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/notifications/NotificationList.test.tsx`
- [x] Hecho

### 5. Documentación

- Ficheros: `docs/specs/frontend/003-pantalla-de-avisos/spec.md` (criterio 5 y decisión 5 remiten a esta spec), `docs/specs/frontend/deuda-tecnica.md` (D-F2 solo cubre el tiempo real), `CHANGELOG.md` (Added), esta spec a `estado: implementada`.
- Test que lo demuestra: no aplica.
- Verificar: revisión del diff.
- [x] Hecho

### 6. Prueba manual en el móvil

- Con el backend arrancado: ciudadano con avisos, comprobar el número, abrir uno, recargar y entrar con otra cuenta.
- [ ] Hecho

## Verificación final

- [x] `cd frontend && npm ci && npm run lint && npm run build && npm test` en verde (pega aquí el resumen)

  ```text
  npm ci         found 0 vulnerabilities
  npm run lint   0 errores; 2 avisos ya existentes (useCatalog.ts, AuditLogPage.tsx), ninguno en ficheros de esta spec
  npm run build  ✓ 152 modules transformed · ✓ built
  npm test       Test Files 47 passed (47) · Tests 449 passed (449)   (con --maxWorkers=2)
  ```

  En local, con todos los hilos (16), 4 o 5 tests de otras pantallas agotan el tiempo de `findBy…`; en `develop` sin este cambio fallan los mismos. Con `--maxWorkers=2` pasan los 449.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1, 2 y 3 → `navigation.test.tsx`
  - Criterio 4 → `NotificationList.test.tsx`
  - Criterio 5 → `UnreadCountProvider.test.tsx` (el número es el de la API, no el de la página)
  - Criterio 6 → `UnreadCountProvider.test.tsx`
  - Criterio 7 → `UnreadCountProvider.test.tsx`
  - Criterio 8 → `navigation.test.tsx`
- [x] Sin cambios en el contrato: solo se usa el de `lifecycle/009`

## ¿Qué haría fallar esto?

- Que la campana muestre el número de la cuenta anterior → lo detecta el test de cambio de usuario del paso 2.
- Que el número baje dos veces → lo detecta el test de abrir el mismo aviso dos veces del paso 4.
- Que un fallo de red rompa la navegación → lo detecta el test de fallo del paso 2.

## Riesgos y notas

- Toca `BottomNav.tsx`, `guards.tsx` y `app.css`, de la base del frontend (P1): declarado en la spec para que lo revise su dueño.
- PR con `Closes #209`.
