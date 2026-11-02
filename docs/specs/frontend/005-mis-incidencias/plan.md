# Plan · 005 · Mis incidencias del ciudadano

Spec: [spec.md](spec.md) · Issue: **#144** (`Closes #144`) · Rama: `feature/frontend-my-incidents`

## Contexto

`/incidents` es el inicio del ciudadano (`homeOf`), pero muestra el hueco "En construcción". Esta spec lo sustituye por la lista de sus incidencias (RF06):
- tarjetas con el título, el estado, la categoría y la última novedad;
- paginación por cursor con "Cargar más";
- estados de carga, vacío y error;
- y el enlace a cada detalle (spec `frontend/004`).

No hay cambios en el backend ni en el contrato.

## Hechos comprobados (Explore y revisión propia)

- **Spec:** `aprobada`, sin ningún `[PENDIENTE]`.

**Ruta:**
- `routes.tsx:19` tiene `'/incidents': placeholder('Mis incidencias')`. Las pantallas se importan de forma estática, como `NotificationsPage`.
- `RequireRole` redirige al personal a `homeOf` sin montar la pantalla, así que el criterio 7 lo da la guarda que ya existe.

**`useCursorList` (P5):**
- `pageSize` está fijo en `'6'` (`useCursorList.ts:17`).
- La URL se monta como `` `${path}?${query}` `` (`:20`), así que no admite `reporter=me` en la ruta.
- No tiene tests propios. Lo usan `IncidentComments`, `IncidentAttachments` e `IncidentHistory`, todos con rutas sin `?`.

**`ListStatus` (P5):**
- Su región `aria-live="polite"` incluye la carga y los errores (con `Alert`, `role="alert"`).
- Botones "Reintentar {label}" o "Volver a cargar" (con `INVALID_PAGE_TOKEN`, hace `reload()`), y "Cargar más {label}".
- Usa `detailApi.errorMessage`, que ya tiene el texto de `INVALID_PAGE_TOKEN`. No hacen falta textos de error propios.

**Otras piezas:**
- `detailApi.categories(signal)` es un `apiFetch` sin caché. El detalle pone "Sin categoría" si el id es nulo.
- `relativeTime` devuelve "ahora mismo", "hace 5 min", "hace 2 h", "ayer", "hace 3 días" o la fecha ("12 oct 2026").
- `Card` es un `<section class="up-card">`. `StatusBadge({ status })` siempre lleva texto. `Button` admite `variant`. `--up-tap: 48px` está en `tokens.css`.

**Contrato** (`openapi.json`):
- `GET /api/v1/incidents`: `reporter` obligatorio y fijo en `me`, `pageSize` de 1 a 100 (20 por defecto) y `pageToken` opcional. Devuelve `CursorPageIncidentSummary` (`items`, `nextPageToken`).
- `IncidentSummary`: `id`, `title`, `status`, `categoryId`, `createdAt` y `updatedAt`. Sin `required` ni `nullable`, así que los tipos generados salen opcionales.
- `GET /api/v1/categories`: `security: []`; sin token solo devuelve las activas.

**Tests:**
- `renderApp(ruta, rol)` monta las rutas reales con la sesión del rol. Con `startApiServer()` y `server.use(http.get(...))` se añaden los endpoints de cada test.
- Modelos a seguir: `NotificationsPage.test.tsx` y `NotificationList.test.tsx` (cargar más con `tokens`, reintentar, `INVALID_PAGE_TOKEN`, contar peticiones).
- `navigation.test.tsx` (P1) abre `/incidents` como ciudadano en `:24`, `:40` y en el `it.each` de `:54`, sin handlers para la lista ni las categorías.

**Maqueta `04-mis-incidencias.png`:**
- Tarjetas blancas con el título a la izquierda, la píldora de estado a la derecha y la línea "Categoría · hace X" debajo.
- Sin filtros ni botón flotante.
- No muestra ni el estado vacío ni "Cargar más": salen de la spec.

## Decisiones contigo y menores

1. **Cambio en P5, contigo.** `useCursorList(path, pageSize = 6)`, y el separador pasa a ser `?` o `&` según la ruta: `` `${path}${path.includes('?') ? '&' : '?'}${query}` ``. El detalle sigue igual: 6 y rutas sin `?`. Esta pantalla llama con `'/api/v1/incidents?reporter=me'` y 20. Se declara en el PR y se pide la revisión de P5.
2. **`navigation.test.tsx` (P1), contigo.** Solo si un test falla o MSW se queja del listado o de las categorías, añado en ese fichero los handlers para el caso `/incidents`, como hizo la 004 con su ruta. Se declara en el PR. Si pasa sin tocarlo, no se toca.
3. **"Actualizada …" (menor).** La línea es "Actualizada " + `relativeTime(updatedAt)`, que da "Actualizada hace 2 h", "Actualizada ayer" o "Actualizada 12 oct 2026". Con "Actualizada hace " + `relativeTime` saldría "Actualizada hace ayer".
4. **"Cargar más" (menor).** `ListStatus` pone "Cargar más incidencias" (`label="incidencias"`), igual que "Cargar más comentarios" en el detalle. El criterio 3 se prueba con ese nombre.
5. **Tipo (menor).** `IncidentSummary = Required<Omit<components['schemas']['IncidentSummary'], 'categoryId'>> & { categoryId?: number | null }`, con el mismo patrón que `Incident` en `detailApi.ts`.
6. **Categoría en la tarjeta (menor).**
   - id nulo: "Sin categoría";
   - id con nombre en la lista de categorías: el nombre;
   - id sin nombre (dada de baja, o la petición de categorías falló): no se pone ningún nombre, y la línea queda solo "Actualizada …".
7. **Nombre accesible del enlace (menor).** La tarjeta entera es un `Link` a `/incidents/{id}`, con `aria-labelledby` apuntando al título. El estado y la línea de detalle quedan como descripción, con `aria-describedby`.

## Pasos

Uno cada vez y en orden; cada paso deja el frontend pasando el lint, compilando y con los tests en verde. Los comandos se ejecutan desde `frontend/`. Cada paso de código lo hace un subagente; yo compruebo el diff y vuelvo a ejecutar el comando.

Ficheros nuevos en `frontend/src/features/incidents/list/`:
- `myIncidentsApi.ts`: la ruta del listado y el tipo `IncidentSummary`.
- `IncidentCard.tsx` y su test.
- `MyIncidentsPage.tsx` y su test.
- `list.css`.

| Paso | Quién | Modelo |
|---|---|---|
| 0 (línea base) y 4 (prueba en el navegador) | yo | — |
| 1, 2 y 3 (código y tests) | subagente general, uno por paso | Sonnet 5.5, esfuerzo `high` |
| 5 (documentación) | subagente general | Sonnet 5.5, esfuerzo `medium` |

### 0. Línea base
- Comprobar que el frontend pasa lo que ejecuta el CI, y anotar el número de ficheros y de tests.
- Copiar este plan a `docs/specs/frontend/005-mis-incidencias/plan.md`.
- Verificar: `npm ci && npm run lint && npm run build && npm test`.
- [x] Hecho: lint y build en verde; 32 ficheros y 280 tests en serie. En paralelo, 3 tests de P5 y P3 (y a veces `LoginPage`) agotan sus esperas por carga en esta máquina; aislados y en serie pasan. Ya pasaba antes de esta spec.

### 1. `useCursorList`: `pageSize` opcional y rutas con query (P5, declarado)
- **Ficheros:**
  - `features/incidents/detail/useCursorList.ts`: el parámetro `pageSize = 6` y el separador `?`/`&`. Nada más.
  - Nuevo `features/incidents/detail/useCursorList.test.ts`.
- **Test que lo demuestra:** `useCursorList.test.ts`, con `renderHook` y MSW, guardando los parámetros de cada petición. Cubre la decisión 2 de la spec.
  - Sin `pageSize`, envía `pageSize=6`: el detalle no cambia.
  - Con 20, envía `pageSize=20`.
  - Con `'/api/v1/incidents?reporter=me'`, la petición lleva `reporter=me` y `pageSize`; y con cursor, también `pageToken`.
- **Verificar:** `npm run lint && npm run build && npm test`. La suite completa demuestra que el detalle, sus tests y los de P5 siguen en verde.
- [x] Hecho: `useCursorList.test.ts` en rojo y después en verde (3 tests); los del detalle, 51 de 51.

### 2. API y tarjeta
- **Ficheros:** `list/myIncidentsApi.ts` (`MY_INCIDENTS_PATH = '/api/v1/incidents?reporter=me'` y el tipo `IncidentSummary`), `list/IncidentCard.tsx` y `list/list.css`.
- **Tarjeta:**
  - `Link` de react-router con `Card`, título, `StatusBadge` y la línea "Categoría · Actualizada …".
  - Solo tokens `--up-*`, con `min-height: var(--up-tap)` y `overflow-wrap: anywhere`.
  - Recibe el nombre de la categoría ya resuelto, o `undefined`.
- **Test que lo demuestra:** `list/IncidentCard.test.tsx`, con `MemoryRouter` y un reloj fijo pasado a `relativeTime`, o un `updatedAt` relativo a `Date.now()`.
  - Criterio 1: el título, el estado en texto ("Asignada") y la línea "Alumbrado público · Actualizada hace 2 h".
  - Criterio 2: el enlace con nombre accesible igual al título y `href="/incidents/42"`.
  - Criterio 6: con `categoryId` nulo, "Sin categoría"; con un id sin nombre, ningún nombre inventado (no aparece "Categoría 9" ni el id).
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: `IncidentCard.test.tsx`, 4 tests en verde.

### 3. Pantalla y ruta
- **Ficheros:**
  - `list/MyIncidentsPage.tsx`.
  - `app/routes.tsx`: el import y la línea de `/incidents`. Nada más.
  - `app/navigation.test.tsx`: solo si hace falta (decisión 2).
- **Pantalla:**
  - `<Page title="Mis incidencias">`, `useCursorList<IncidentSummary>(MY_INCIDENTS_PATH, 20)` y una lista `<ul>` de `IncidentCard`.
  - Las categorías se piden una vez al montar la pantalla, con `detailApi.categories(signal)`. Si fallan, se ignora el error.
  - `ListStatus` con `empty={false}` y `label="incidencias"`.
  - Estado vacío propio: "Todavía no has registrado ninguna incidencia." y un enlace "Crear incidencia" a `/incidents/new`, de 48 px.
- **Test que lo demuestra:** `list/MyIncidentsPage.test.tsx`, con `renderApp('/incidents', rol)` y MSW, siguiendo el modelo de `NotificationList.test.tsx`.
  - Criterio 1: tarjetas en el orden de la API, con el título, el estado, la categoría y "Actualizada …". La petición lleva `reporter=me` y `pageSize=20`.
  - Criterio 2: al pulsar una tarjeta, la ruta pasa a `/incidents/{id}`.
  - Criterio 3: "Cargar más incidencias" añade la página siguiente detrás, sin repetir un id que llegue en las dos páginas. Los tokens enviados son `[null, 'cursor-2']`, y sin más páginas el botón desaparece.
  - Criterio 4: con una lista vacía, el mensaje y el enlace "Crear incidencia" a `/incidents/new`, sin "No hay incidencias."
  - Criterio 5: con un 500, una alerta y "Reintentar incidencias", que vuelve a pedir la lista y la muestra. Con `INVALID_PAGE_TOKEN` en la segunda página, "Volver a cargar" pide desde el principio (tokens `[null, 'roto', null]`).
  - Criterio 6: las categorías se piden una sola vez, aunque se cargue otra página. Si fallan (500), las tarjetas se muestran sin nombres de categoría.
  - Criterio 7: con `OPERATOR`, `TECHNICIAN` y `ADMIN`, acaba en `/inbox` y el listado no se pide (contador a 0).
  - Criterio 8: la carga ("Cargando incidencias…", `role="status"`) y el error (`role="alert"`) están dentro de un `aria-live`, y no aparece "En construcción".
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: `MyIncidentsPage.test.tsx`, 12 tests en verde. `navigation.test.tsx` no hizo falta tocarlo (sus 16 tests pasan y MSW no se queja).

### 4. Prueba en el navegador a 360 px (yo, criterio 8)
- Backend con el perfil `dev` y un `JWT_SECRET` aleatorio de un solo uso, y `npm run dev`.
- Entrar como `ciudadano@urbanpulse.dev`, crear un par de incidencias por la API y abrir `/incidents` con la ventana a 360 px (Chrome).
- Comprobar que no hay desbordamiento horizontal, que las tarjetas y los controles miden al menos 48 px, que la tarjeta lleva al detalle y que el vacío y el "Crear incidencia" se ven bien.
- Al terminar, paro el backend y Vite. Si no se puede hacer, lo dejo como NO VERIFICADO en el informe.
- [x] Hecho: en un iframe de 360 px (viewport de 358 px), `scrollWidth` de 343, sin desbordamiento. Ningún enlace ni botón visible mide menos de 48 px. 9 tarjetas con el estado y "Categoría · Actualizada …". La tarjeta lleva a `/incidents/9`. El vacío muestra "Crear incidencia", de 48 px, a `/incidents/new`. Se probó en `127.0.0.1:5174`, porque en `localhost:5173` contestaba el service worker de otra aplicación del navegador.

### 5. Documentación
- **`CHANGELOG.md`, en `[Unreleased]` → `### Added`:** una entrada con el estilo de la 003 y la 004. Pantalla "Mis incidencias" del ciudadano (spec `frontend/005`, RF06): `/incidents` lista sus incidencias en el orden de la API, con estado, categoría y "Actualizada …", "Cargar más" por cursor, vacío con "Crear incidencia", errores por `code` en `aria-live`, y `pageSize` opcional en `useCursorList` (P5).
- **Spec:** pasa a `estado: implementada` al final, tras la verificación. No hay deuda nueva.
- [x] Hecho: entrada en `CHANGELOG.md` → `[Unreleased]` → `Added`; la spec pasa a `implementada`.

## Verificación final

- [x] `cd frontend && npm ci && npm run lint && npm run build && npm test`: lint y build en verde. Los tests, 35 ficheros y 299 tests en serie; en paralelo fallan por tiempo los mismos tests de P5, P3 y P1 de la línea base (ver el informe).
- [x] `spec-verifier`: LISTO, sin hallazgos críticos ni importantes. Corregidos los MENOR 1 (`focus-visible` repetido), 3 (comentario del hook) y 4 (estado de la spec y casillas). El MENOR 2 (enlace con las clases de `Button`) se avisa en el PR.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `MyIncidentsPage.test` (orden y contenido) e `IncidentCard.test`
  - Criterio 2 → `MyIncidentsPage.test` (navega) e `IncidentCard.test` (`href`)
  - Criterio 3 → `MyIncidentsPage.test` (cargar más)
  - Criterio 4 → `MyIncidentsPage.test` (vacío)
  - Criterio 5 → `MyIncidentsPage.test` (reintentar e `INVALID_PAGE_TOKEN`)
  - Criterio 6 → `MyIncidentsPage.test` (una sola petición y fallo de categorías) e `IncidentCard.test` (nula o sin nombre)
  - Criterio 7 → `MyIncidentsPage.test` (personal redirigido, sin petición)
  - Criterio 8 → `MyIncidentsPage.test` (`aria-live`) y el paso 4 (360 px y 48 px)
  - Decisión 2 (P5) → `useCursorList.test`
- [x] `docs/api/openapi.json` sin cambios (no cambia el contrato).
- [x] `workspace.dsl` y ADR: no aplica, porque no cambia la estructura.

## ¿Qué haría fallar esto?

- **Se rompe el detalle por el cambio en el hook:** lo detectan `useCursorList.test` (el 6 por defecto) y los tests del detalle, en la suite completa.
- **`reporter=me` se pierde o `pageSize` desaparece:** `useCursorList.test` y el criterio 1, que comprueba los parámetros de la petición.
- **Las categorías se piden en cada página o en cada tarjeta:** el contador del criterio 6.
- **Se inventa un nombre de categoría ("Categoría 9"):** `IncidentCard.test`.
- **El personal ve la pantalla o se pide el listado:** el criterio 7, con el contador a 0.
- **Desbordamiento a 360 px o controles de menos de 48 px:** el paso 4. jsdom no mide el diseño.
- **`navigation.test.tsx` falla por la petición nueva:** la decisión 2, con el handler solo para `/incidents`.

## Riesgos y notas

- **Fuera de P2 se tocan solo** `useCursorList.ts`, con su test nuevo (P5), y, si hace falta, `navigation.test.tsx` (P1). Los dos se declaran en el PR, con la revisión de P5 y de P1.
- **Los tipos generados no se suben;** se generan al ejecutar `npm test` y `npm run build`.
- **No cambian** `access.ts`, `BottomNav`, `ui/`, `lib/` ni el backend.
