# Plan · 022 · Panel de auditoría

Spec: [spec.md](spec.md) · Issue [#206](https://github.com/josejavigb/urbanpulse-/issues/206)

- Las rutas son relativas a `frontend/`, salvo que se diga otra cosa.
- En cada paso, primero el test y después el código mínimo.
- Va en dos PR, para que cada una se revise bien:

| PR | Pasos | Qué se puede usar | Issue |
|---|---|---|---|
| 1 | 1 a 4 bis | La historia de una incidencia | `Refs #206` |
| 2 | 5 a 7 | Los indicadores | `Closes #206` |

La PR 1 necesita en `develop` las consultas del servicio (spec `lifecycle/024`, las dos partes).

## PR 1 · Historia

### 1. Conexión con el servicio (criterios 29, 30 y 36)

- Ficheros:
  - `package.json`: `generate:api` genera también `src/api/generated/audit.d.ts` desde `../services/audit/docs/openapi.json`. Al ir en el mismo script, vale para `dev`, `build`, `test` y la compilación del contexto urbano.
  - `vite.config.ts`: `/audit/api` va a `AUDIT_PROXY_TARGET` (por defecto, `http://localhost:8082`) sin el prefijo `/audit`. `vite preview` usa el mismo proxy. Si la petición falla, Vite escribe su dirección: antes se le quitan los parámetros.
  - `Dockerfile`: copia `services/audit/docs/openapi.json`.
  - `../docker-compose.yml`: `AUDIT_PROXY_TARGET: http://audit-service:8080` en `frontend`.
- Test que lo demuestra:
  - `src/api/generated.test.ts`: el contrato del servicio tiene `/api/v1/audit-events`. Si no se genera, no compila.
  - `src/api/auditProxy.test.ts`, nuevo: lee la configuración con `resolveConfig` de Vite y comprueba el destino, que se quita el prefijo y que ninguna clave del proxy coincide con `/audit-logs` ni con `/audit-panel`. Con el servicio parado responde 502 y lo que se escribe no lleva el UUID.
- Verificar: `npm run build && npx vitest run src/api` y, en la raíz, `docker compose --profile app build frontend`
- [x] Hecho

### 2. Peticiones y estados (criterios 12, 13 y 23 a 26)

- Ficheros, en `src/features/lifecycle/audit/`:
  - `auditApi.ts`: los tipos, tomados de `generated/audit`, y las funciones que montan la dirección de cada consulta.
  - `useAuditItems.ts`: pide una dirección y da `items`, `error`, `retry`, `hasMore`, `loadMore`, `loadingMore` y `moreError`. Las cinco respuestas traen `items`, así que basta un hook. Al cambiar la dirección, cancela la petición anterior y descarta las páginas tardías.
  - `AuditState.tsx`: "Cargando…", el texto de vacío, o el error con "Reintentar". Usa `messageForError` con textos propios para `REQUEST_FAILED` (servicio caído) y `MALFORMED_REQUEST`.
- Test que lo demuestra: `useAuditItems.test.tsx`, con un componente mínimo:
  - carga, vacío, 500 con `code` y 502 sin `code`, cada uno con su texto;
  - "Reintentar" repite la petición;
  - dos páginas seguidas; una página que falla conserva lo cargado;
  - una respuesta tardía de otra dirección se descarta.
- Verificar: `npx vitest run src/features/lifecycle/audit`
- [x] Hecho

### 3. Pantalla y ruta (criterios 3 a 11, 14, 28 y 35)

- Ficheros:
  - `src/features/lifecycle/audit/AuditPanelPage.tsx`: el título, el aviso de lo que cubre y la historia.
  - `src/features/lifecycle/audit/AuditHistory.tsx`: la lista y "Cargar más", con `AuditFilters.tsx` (el formulario), `AuditEventItem.tsx` (un evento y sus botones) y `auditActor.ts` (quién lo hizo). Los textos de acciones y recursos son los de `adminMessages.ts`.
  - `src/features/lifecycle/audit/audit.css`: solo lo que no cubra `admin.css`, con las variables `--up-*`.
  - `src/app/access.ts` y `src/app/routes.tsx`: `/audit-panel`.
  - `src/features/identity/admin/auditDates.ts` y `AuditLogPage.tsx`: `isDay` cambia de sitio, sin cambiar lo que hace. Una fecha imposible en la URL se ignora, en vez de romper la pantalla.
- Test que lo demuestra:
  - `AuditHistory.test.tsx`: los criterios 4 a 11, 14 y 35, comprobando los parámetros de cada petición. "Ver su historia" quita los demás filtros, y "Atrás" los recupera.
  - `src/features/identity/admin/auditDates.test.ts`: `isDay` con un día válido, uno que no existe y un texto.
  - `src/app/navigation.test.tsx`: acceso denegado para los tres roles, sin peticiones a `/audit/api`; y el 401 que vuelve a la misma dirección.
  - `AuditLogPage.test.tsx`, sin cambios, sigue en verde.
- Verificar: `npx vitest run src/features/lifecycle/audit src/features/identity/admin src/app`
- [x] Hecho

### 4. Accesos y documentos (criterios 1 y 2)

- Ficheros:
  - `src/app/TopNav.tsx`: "Panel", en la cabecera del auditor.
  - `src/features/identity/admin/AdminHomePage.tsx`: "Panel de auditoría", después de "Auditoría".
  - En `../docs/`: la tabla de rutas y la cabecera en la spec `frontend/001`; `development.md` (cómo ver el panel en local); y la relación en `architecture/workspace.dsl`.
  - `README.md` del frontend y `../CHANGELOG.md`.
- Test que lo demuestra:
  - `navigation.test.tsx`: la cabecera del auditor pasa a `/audit-logs`, `/audit-panel`, `/notifications` y `/profile`. El test cambia porque cambia lo que se espera, y sigue comprobando la lista exacta.
  - `AdminHomePage.test.tsx`: la entrada nueva y su enlace.
- Verificar: `npm run lint && npx vitest run src/app src/features/identity/admin`
- [x] Hecho

### 4 bis. Del número a la historia (criterios 32 a 34)

- Ficheros:
  - `../src/main/java/com/urbanpulse/backend/identity/web/AuditLogEntryResponse.java`: `incidentUuid`.
  - `../docs/api/openapi.json`, regenerado con `OpenApiContractTest`.
  - `src/features/lifecycle/audit/auditApi.ts`: la función que construye la dirección de una historia, con `URLSearchParams`. La usan las dos pantallas.
  - `src/features/identity/admin/AuditLogPage.tsx`: "Ver su historia".
- Test que lo demuestra:
  - `AuditLogControllerTest`: la respuesta entera, campo a campo, con `incidentUuid` y sin él. Los tests de 401 y 403 no se tocan.
  - `AuditLogQueryIntegrationTest`: una entrada guardada con UUID lo devuelve.
  - `AuditLogPage.test.tsx`: el enlace con UUID y sin él, para los dos roles; y el recorrido de filtrar por un número, abrir su historia y volver.
- Verificar: en la raíz, `./mvnw -q -Dtest='AuditLog*Test,OpenApiContractTest' test`; y `npx vitest run src/features/identity/admin src/features/lifecycle/audit`
- [x] Hecho

## PR 2 · Indicadores

### 5. Tabla con barras (criterios 21 y 37)

- Ficheros: `src/ui/BarTable.tsx` y `src/ui/ui.css`. Recibe el título, las columnas y las filas con sus cifras ya formateadas. Todas las barras de una tabla comparten escala. Si no cabe a lo ancho, se desplaza dentro de su tarjeta, también con el teclado. No tiene altura máxima salvo que se pida con `limited`: entonces avisa con "Más filas ↓" mientras queden filas debajo.
- Test que lo demuestra: `src/ui/BarTable.test.tsx`: es una tabla con título y cabeceras, cada cifra está en texto, la barra lleva `aria-hidden`, la mayor ocupa todo el ancho y con todo a cero no falla. Con `limited`, el aviso sale solo si quedan filas debajo, y se revisa al desplazar, al cambiar las filas y al cambiar el tamaño.
  - `AuditIndicators.test.tsx`: solo las dos tablas por periodo tienen límite y aviso.
- Verificar: `npx vitest run src/ui/BarTable.test.tsx`
- [x] Hecho

### 6. Los cuatro indicadores (criterios 15 a 20, 22, 24 y 27)

- Ficheros:
  - `src/features/lifecycle/audit/AuditIndicators.tsx`: el selector de periodo y agrupación, y las cuatro tarjetas, cada una con su `useAuditItems`.
  - `src/features/lifecycle/audit/AuditPanelPage.tsx`: los enlaces "Historia" e "Indicadores", con `aria-current`.
  - `src/features/lifecycle/audit/audit.css`.
- Test que lo demuestra: `AuditIndicators.test.tsx`:
  - el periodo inicial, con el reloj fijado a las 00:30 de Madrid, cuando en UTC aún es el día anterior;
  - los parámetros de las cuatro peticiones, antes y después de aplicar otro periodo;
  - las cifras de cada tabla son las de la respuesta;
  - un indicador falla y los otros tres se ven; "Reintentar" repite solo ese;
  - los cuatro responden 422 y el aviso sale una vez;
  - con "Historia" abierta no se pide ningún indicador.
- Verificar: `npx vitest run src/features/lifecycle/audit`
- [x] Hecho

### 7. Comprobación con el servicio real y cierre (criterio 31)

- Ficheros: `../CHANGELOG.md`, y `spec.md` con `estado: implementada`.
- Prueba a mano, con los contenedores de la aplicación y los usuarios de ejemplo:
  - crear, validar y asignar una incidencia, y abrir su historia desde uno de sus eventos y desde su número, como auditor y como administrador;
  - filtrar "Historia" por una acción y un día, contar los eventos y comprobar que "Actividad" da lo mismo;
  - parar el servicio de auditoría: sale el aviso de servicio caído y el resto de la web funciona. Al arrancarlo, "Reintentar" recupera los datos;
  - recargar `/audit-logs` y `/audit-panel`;
  - los cuatro anchos, los dos temas y el teclado.
- Verificar: `npm run lint && npm run build && npm test`
- [x] Hecho

## Verificación final

- [ ] CI en verde en las dos PR
- [ ] Cada criterio tiene su comprobación:

| Criterios | Dónde |
|---|---|
| 1, 2 | `navigation.test.tsx`, `AdminHomePage.test.tsx` |
| 3, 28 | `navigation.test.tsx` y, para el 403, `AuditHistory.test.tsx` |
| 4 a 11, 14, 35 | `AuditHistory.test.tsx` |
| 12, 13, 23, 25, 26 | `useAuditItems.test.tsx` |
| 24 | `AuditHistory.test.tsx`, `AuditIndicators.test.tsx` |
| 15 a 20, 22, 27 | `AuditIndicators.test.tsx` |
| 21 | `BarTable.test.tsx` |
| 37 | `BarTable.test.tsx`, `AuditIndicators.test.tsx` |
| 29, 30 | `auditProxy.test.ts`, `generated.test.ts` y la imagen de Docker |
| 31 | A mano, paso 7 |
| 32 | `AuditLogControllerTest`, `AuditLogQueryIntegrationTest`, `OpenApiContractTest` |
| 33, 34 | `AuditLogPage.test.tsx` |
| 36 | `auditProxy.test.ts` |

- [ ] `docs/api/openapi.json` solo gana `incidentUuid`, y `services/audit/docs/openapi.json` no cambia

## ¿Qué haría fallar esto?

- **El proxy se lleva `/audit-logs`** → `auditProxy.test.ts` y la recarga del paso 7.
- **La imagen no compila por falta del contrato** → la construcción de la imagen en el paso 1.
- **El servicio tiene otra `JWT_PUBLIC_KEY`** → responde 401 y la web cierra la sesión al abrir el panel. Se ve en la prueba del paso 7; Docker Compose da la misma clave a los dos.
- **Los tipos del contrato cambian** → `npm run build` deja de compilar.

## Riesgos y notas

- El servicio no da el nombre de quien hizo la acción si es un ciudadano, y la web no lo busca en otro sitio (**minimización de datos**).
- Hasta que exista el proxy de producción, el panel funciona con `npm run dev` y con Docker Compose.
