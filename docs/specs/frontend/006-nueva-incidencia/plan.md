# Plan · 006 · Nueva incidencia

Spec: [spec.md](spec.md) · Issue: **#145** (`Closes #145`) · Rama: `feature/frontend-new-incident` (apilada sobre #146: "Depende de #146")

## Contexto

`/incidents/new` muestra el hueco "En construcción", así que no se puede registrar una incidencia desde la web, que es el flujo principal de la demo. Esta spec lo sustituye por el formulario de alta (RF03–RF05):
- título, categoría opcional y descripción;
- ubicación por mapa, GPS o coordenadas;
- hasta 5 fotos o vídeos, que se suben después de crear la incidencia;
- al terminar, el formulario lleva al detalle.

No hay cambios en el backend ni en el contrato.

## Hechos comprobados (Explore y revisión propia)

- **Spec:** `aprobada`, sin ningún `[PENDIENTE]`.

**Ruta:**
- `routes.tsx:21` tiene `'/incidents/new': placeholder('Nueva incidencia')`.
- `access.ts:13` permite la ruta a todos los roles, y `IncidentService.create` no exige rol.
- `navigation.test.tsx:54-63` (P1) abre cada ruta protegida y espera el `h1` igual a `screen`. Por eso el título de `Page` tiene que ser exactamente "Nueva incidencia".
- Ese test no tiene handlers para las categorías. La petición sin handler falla y la página sigue mostrando el título, como pasó con la 005. No se toca.

**Piezas que se reutilizan (solo se importan):**
- `Page({ title, back })`.
- `TextField`:
  - `multiline`, `maxLength`, `showCounter`, `inputMode` y `error`, con `aria-invalid` y `aria-describedby` ya enlazados.
  - Su `...rest` va al final, así que no hay que pasarle `aria-*` o se pierde el enlace con el error.
- `SelectField` (`options`, `placeholder`, `error`), `Card` y `Alert` (error → `role="alert"`, info → `role="status"`).
- `Button`: con `loading` se deshabilita y pone "Enviando…". El progreso va en una línea aparte.
- `apiFetch`:
  - Con `FormData`, lo envía tal cual.
  - `ApiError` trae `status`, `code` y `errors: { field: string | null; message }[]`.
- `messageFor` y `messageForError` (`lib/errors.ts`).
- `detailApi.categories` y `detailApi.upload(id, file)` (campo `file`).
- `detailApi.errorMessage`, que ya tiene textos para `PAYLOAD_TOO_LARGE`, `ATTACHMENT_TYPE_NOT_ALLOWED`, `INCIDENT_NOT_ACCEPTING_ATTACHMENTS` e `INCIDENT_NOT_FOUND`.
- El tipo `Category` (`detailApi.ts`) y `MALAGA_CENTER` (`urbancontext/map-settings.ts`, el único export).

**Lo que no está exportado en P5:**
- `ALLOWED`, la lista de tipos de `IncidentAttachments.tsx:11`. Exportarla desde un fichero de componentes da el aviso `react(only-export-components)`; lo he comprobado con oxlint, y hoy el lint está a 0 avisos. Se resuelve con la decisión 1.
- El límite de 20 MiB, que está en línea (`20 * 1024 * 1024`).
- La URL de las teselas y la atribución, que están en línea en `ContextMap.tsx` y en `IncidentLocation.tsx`. La spec solo deja importar `MALAGA_CENTER`, así que `LocationPicker` escribe las mismas dos cadenas, como ya hace `IncidentLocation`.

**Contrato (backend y `openapi.json`):**
- `IncidentCreateRequest`:
  - `title`: `@NotBlank`, hasta 200.
  - `description`: hasta 5000.
  - `categoryId`: opcional.
  - `latitude`: obligatoria, ±90. `longitude`: obligatoria, ±180.
  - `locationSource`: obligatorio (`GPS`, `MAP` o `MANUAL`).
  - `accuracyMeters`: `@PositiveOrZero`.
  - Un `@AssertTrue isAccuracyConsistentWithLocationSource()` aplica `LocationSource.accepts`: con GPS, ≥ 0 y obligatoria; con `MAP` o `MANUAL`, nula.
- El 422 sale de `ApiExceptionHandler.FieldViolation.of`, con `FieldError.getField()`. Para el getter `is…` el campo es `accuracyConsistentWithLocationSource`, igual que dice la spec. Ningún test HTTP lo comprueba: solo lo hace `IncidentCreateRequestValidationTest`, con el `propertyPath`. Por si acaso, el cliente también lleva a la ubicación `accuracyMeters`, y cualquier campo desconocido o `null` sale en el aviso general.
- `INVALID_CATEGORY`: 422 sin campo (`IncidentService:70`).
- Adjuntos: `POST /incidents/{id}/attachments`, multipart con el campo `file`. Responde 201 `AttachmentResponse`. Errores:
  - 413 `PAYLOAD_TOO_LARGE`, a partir de `max-file-size: 20MB`. Spring cuenta 1024², así que son 20 971 520 bytes, como la spec.
  - 422 `ATTACHMENT_TYPE_NOT_ALLOWED`, por la firma, y también con 0 bytes.
  - 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`.
  - 404 `INCIDENT_NOT_FOUND`, 403 y 401.
  - El dueño siempre puede subir.
- `openapi.json` solo documenta los 201. No se cambia.

**Tests:**
- `ContextMap.test.tsx` simula `react-leaflet` con `vi.mock`: `MapContainer`, `TileLayer`, `CircleMarker` y `Popup` como `div`, y `useMap` → `{ setView }`.
  - No hay simulación de clic en el mapa.
  - No hay ningún uso ni simulación de `navigator.geolocation` ni de `isSecureContext` en `src/`.
- `IncidentAttachments.test.tsx` sube archivos con `userEvent.upload` y `applyAccept: false`.
  - Hace `vi.stubGlobal('File', NodeFile)` y `stubGlobal('FormData', …)` para que MSW lea el multipart.
  - Fija el tamaño con `Object.defineProperty(file, 'size', …)`.

**Maqueta `05-nueva-incidencia.png`:** en este orden:
- Título, Categoría, Descripción y Ubicación (mapa).
- El botón "Usar mi ubicación (GPS)" con borde.
- "Toca el mapa para mover el punto. Origen: **Mapa**."
- Un botón de archivos con borde discontinuo y la ayuda "JPG, PNG o MP4 · máximo 20 MB".
- "Enviar incidencia" ancho, abajo.

La maqueta pone "Añadir foto" y un pin; manda la spec: "Añadir foto o vídeo" y `CircleMarker`.

## Decisiones contigo y menores

1. **Tipos admitidos (P5, contigo).** `ALLOWED` se mueve de `IncidentAttachments.tsx` a `detailApi.ts`, como `export const ALLOWED_ATTACHMENT_TYPES = ['image/jpeg', 'image/png', 'video/mp4']`. `IncidentAttachments.tsx` lo importa en vez de declararlo: unas 3 líneas, sin cambio de comportamiento y con 0 avisos de lint. Es el único cambio fuera de P2; se declara en el PR y se pide la revisión de P5.
2. **Coordenadas como texto (menor).**
   - El estado único de la spec es `{ latitude: string, longitude: string, source, accuracyMeters? }`, en texto para conservar lo que se escribe, con coma incluida.
   - El mapa y el GPS escriben los números con punto y 6 decimales.
   - Se aceptan `^-?\d+([.,]\d+)?$` y el rango. Se envía `Number` con la coma cambiada por punto.
3. **Errores de ubicación (menor).**
   - Sin punto: "Marca la ubicación: toca el mapa, usa el GPS o escribe las coordenadas." Se enlaza a los campos Latitud y Longitud (`aria-invalid`, `aria-describedby`) y al grupo "Ubicación".
   - Fuera de rango o no numérico: el error en su campo.
4. **GPS (menor).** Se comprueba al pulsar el botón, con `getCurrentPosition(ok, fail, { enableHighAccuracy: true, timeout: 10000 })`. Textos propios:
   - sin contexto seguro: "El GPS solo funciona con HTTPS…";
   - sin `navigator.geolocation`: "Este navegador no ofrece ubicación…";
   - código 1: "Has denegado el permiso de ubicación…";
   - código 3: "El GPS ha tardado demasiado…";
   - código 2: "No se ha podido obtener tu ubicación…".

   Todos terminan en "Toca el mapa o escribe las coordenadas." El origen se muestra como "GPS (± 12 m)", con `Math.round`.
5. **El mapa sigue al punto (menor).** Con GPS o coordenadas válidas, un hijo con `useMap().setView(punto)` centra el mapa. Con un clic en el mapa no hace falta.
6. **Subidas (menor).**
   - Se intentan todas, una a una, aunque falle alguna.
   - El motivo de cada fallo es `detailApi.errorMessage(error).title`, el texto del detalle, nunca el del servidor.
   - Con fallos, el `fieldset` del formulario queda `disabled` y se muestra el resumen con "Ver la incidencia". Ese botón navega a `/incidents/{id}`.
   - Si todo va bien, `navigate('/incidents/{id}', { replace: true })`, para que "atrás" no vuelva al formulario ya enviado.
7. **Doble envío (menor).** Un `useRef` corta el segundo envío y `Button loading` deshabilita el botón. El progreso "Subiendo 2 de 3…" va en un `role="status"`.
8. **`INVALID_CATEGORY` (menor).**
   - Error en el desplegable: "Esa categoría ya no está disponible. Elige otra o envía sin categoría."
   - Se vuelven a pedir las categorías. Si la elegida ya no está, el desplegable vuelve a "Sin categoría".
9. **Archivos (menor).**
   - Un `<input type="file" multiple accept="image/jpeg,image/png,video/mp4">` visualmente oculto, con un `<label>` con aspecto de botón ("Añadir foto o vídeo", 48 px y borde discontinuo) y la ayuda "JPG, PNG o MP4 · máximo 20 MB".
   - Después de cada elección se vacía el input, para poder elegir otra vez el mismo archivo.
   - Lista con el nombre y un botón "Quitar <nombre>".
   - Los rechazos se muestran con su motivo en un `role="alert"`:
     - "Solo puedes añadir 5 archivos.";
     - "No es JPEG, PNG ni MP4.";
     - "Está vacío.";
     - "Ocupa más de 20 MB.".
10. **Ficheros.** Los de la spec: `NewIncidentPage.tsx`, `LocationPicker.tsx` y `newIncidentApi.ts`.
    - La lógica pura (validar el formulario, interpretar coordenadas, comprobar archivos, campo de `errors[]` → campo del formulario) va en `newIncidentApi.ts`, un fichero sin componentes, para no disparar `only-export-components`.
    - Más `new.css`, sus tests, y la selección de archivos dentro de la página.

## Cómo se simulan el mapa y el GPS

**`react-leaflet`:** `vi.mock('react-leaflet', …)` en `LocationPicker.test.tsx` y `NewIncidentPage.test.tsx`, con `vi.hoisted` para compartir los manejadores.
- `MapContainer` es un `div data-testid="map"` con `data-center` y sus hijos.
- `TileLayer` guarda sus `eventHandlers`. El test lanza `tileerror` con `act(() => tileHandlers.tileerror())`, para el aviso de teselas del criterio 11.
- `CircleMarker` es un `div data-testid="marker"` con `data-center`.
- `useMapEvents(handlers)` guarda los manejadores. El clic se simula con `act(() => mapHandlers.click({ latlng: { lat: 36.72, lng: -4.42 } }))`. `LocationPicker` registra el clic con `useMapEvents` en un hijo del mapa.
- `useMap` devuelve `{ setView: vi.fn() }`, para comprobar que el mapa sigue al GPS y a las coordenadas.

**`navigator.geolocation` y el contexto seguro:** en cada test, con `Object.defineProperty(..., { configurable: true })` y restaurado en `afterEach`.
- `window.isSecureContext`: `true` por defecto; `false` para el caso HTTPS.
- `navigator.geolocation`:
  - concedido: `{ getCurrentPosition: vi.fn(ok => ok({ coords: { latitude, longitude, accuracy: 12.4 } })) }`;
  - denegado: `fail({ code: 1 })`;
  - tiempo agotado: `fail({ code: 3 })`;
  - ausente: se define `undefined`, y el código comprueba `navigator.geolocation` antes de usarlo.

**Archivos:** como en `IncidentAttachments.test.tsx`:
- `userEvent.setup({ applyAccept: false })`;
- `NodeFile` (de `node:buffer`) y el `FormData` nativo con `vi.stubGlobal` en los tests que suben a MSW;
- el tamaño con `Object.defineProperty(file, 'size', { value: 20 * 1024 * 1024 + 1 })`.

## Pasos

Uno cada vez y en orden; cada paso deja el frontend pasando el lint (0 avisos), compilando y con los tests en verde. Los comandos se ejecutan desde `frontend/`. Cada paso de código lo hace un subagente general; yo reviso el diff y vuelvo a ejecutar el comando. La suite completa se ejecuta con `npm test` y, si aparecen los tiempos de espera conocidos de las pruebas en paralelo, también con `npx vitest run --no-file-parallelism`. Lo indico en el informe.

| Paso | Quién | Modelo |
|---|---|---|
| 0 (línea base) y 7 (navegador a 360 px) | yo | — |
| 1–6 (código y tests) | subagente general, uno por paso | Sonnet 5.5, esfuerzo `high` |
| 8 (documentación) | subagente general | Sonnet 5.5, esfuerzo `medium` |

Hasta el paso 6 la página aún no está en `routes.tsx`. Los tests la montan con `renderWithSession(<RouterProvider router={createMemoryRouter([{ path: '/incidents/new', element: <NewIncidentPage /> }, { path: '/incidents/:id', element: <h1>Detalle</h1> }], { initialEntries: ['/incidents/new'] })} />, 'CITIZEN')` y `startApiServer()`, con `server.use` para las categorías, el alta y las subidas.

### 0. Línea base
- Comprobar que el frontend pasa lo que ejecuta el CI, y anotar el número de ficheros y de tests.
- Copiar este plan a `docs/specs/frontend/006-nueva-incidencia/plan.md`.
- Verificar: `npm ci && npm run lint && npm run build && npm test`.
- [x] Hecho: línea base 35 ficheros / 299 tests en verde (secuencial), lint 0 avisos, build OK.

### 1. Estado y validación del formulario
- **Ficheros (nuevos en `features/incidents/new/`):**
  - `newIncidentApi.ts`: el tipo `IncidentCreateRequest` (de `components`), `validateForm(form)` con los errores por campo, y los textos propios de los campos.
  - `NewIncidentPage.tsx`:
    - `<Page title="Nueva incidencia" back>` y un `<form noValidate>`;
    - `TextField` Título (`maxLength` no se pone, para poder detectar más de 200) y `SelectField` Categoría;
    - el `TextField multiline` Descripción;
    - un grupo "Ubicación" que de momento solo muestra su error;
    - `Button type="submit" block` con "Enviar incidencia".
  - `new.css` (tokens `--up-*`).
- **Categorías:** se piden una vez al montar con `detailApi.categories(signal)`, con "Sin categoría" (valor `''`) como opción por defecto. Si fallan: `Alert tone="info"` "No se han podido cargar las categorías. Puedes enviarla sin categoría."
- **Test que lo demuestra:** `new/NewIncidentPage.test.tsx`.
  - Criterio 1:
    - vacío → "Enviar incidencia" no llama a la API (contador a 0), el título y el grupo Ubicación quedan con `aria-invalid` o descripción accesible;
    - un título de 201 caracteres o una descripción de 5001 → error en su campo y ninguna petición.
  - Criterio 2:
    - las opciones son "Sin categoría" y las activas, y la opción por defecto es "Sin categoría";
    - con un 500 del catálogo, aparece el aviso y el formulario sigue disponible.
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: `NewIncidentPage.test.tsx`, 5 tests.

### 2. `LocationPicker` (mapa, GPS y coordenadas)
- **Ficheros:**
  - `new/LocationPicker.tsx`:
    - `MapContainer` centrado en `MALAGA_CENTER` (zoom 13);
    - `TileLayer` de OSM con su atribución y `tileerror` → aviso "No se puede cargar el mapa. Escribe las coordenadas.";
    - `CircleMarker` solo si hay un punto válido;
    - el hijo `useMapEvents({ click })` → `MAP` sin precisión, y el hijo `useMap().setView` para GPS y coordenadas;
    - el botón "Usar mi ubicación (GPS)" (`variant="secondary" block`);
    - la línea "Toca el mapa para mover el punto. Origen: <b>Mapa / GPS (± N m) / Coordenadas</b>";
    - los `TextField` Latitud y Longitud con `inputMode="decimal"`: editarlos pone `MANUAL` sin precisión.
    - Las props son `value`, `onChange` y los errores.
  - `newIncidentApi.ts`: `parseCoordinate(text, max)` y los errores de ubicación en `validateForm`.
  - `NewIncidentPage.tsx`: monta `LocationPicker` en el grupo Ubicación.
  - `new.css`: alto del mapa.
- **Test que lo demuestra:** `new/LocationPicker.test.tsx`, con las simulaciones de arriba.
  - Criterio 3: un clic en el mapa → `onChange` con `source: 'MAP'` y sin `accuracyMeters`, marcador en el punto y "Origen: Mapa".
  - Criterio 4:
    - GPS concedido → coordenadas en los campos, "Origen: GPS (± 12 m)" y `setView`, y `accuracyMeters` igual a 12.4;
    - después, un clic en el mapa o editar la latitud quita la precisión.
  - Criterio 5: denegado, tiempo agotado, sin `geolocation` y `isSecureContext = false`. Cada caso muestra su aviso propio, y el mapa y los campos siguen funcionando.
  - Criterio 6: `36,72` y `-4,42` → `MANUAL` y marcador. `91`, `-181` y `abc` → error en su campo.
  - Criterio 11 (teselas): con `tileerror`, el aviso aparece y los campos siguen disponibles.
  - En `NewIncidentPage.test`, criterios 1 y 6: sin punto o con coordenadas no válidas, Latitud tiene `aria-invalid` y no se llama a la API.
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: `LocationPicker.test.tsx` (10 tests), `newIncidentApi.test.ts` y 2 casos más en `NewIncidentPage.test.tsx`; 33 tests en `new/`.

### 3. Archivos (con el cambio declarado en P5)
- **Ficheros:**
  - `features/incidents/detail/detailApi.ts`: `export const ALLOWED_ATTACHMENT_TYPES`.
  - `features/incidents/detail/IncidentAttachments.tsx`: importa esa constante en lugar de declarar `ALLOWED`. Las referencias usan el nuevo nombre, sin ningún otro cambio.
  - `new/newIncidentApi.ts`: `MAX_ATTACHMENTS = 5`, `MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024` y `checkFile(file)` → motivo o `undefined`.
  - `new/NewIncidentPage.tsx`: la selección, la lista con "Quitar" y los rechazos (decisión 9).
  - `new.css`: el botón de archivos con borde discontinuo.
- **Test que lo demuestra:** en `NewIncidentPage.test.tsx`, el criterio 7:
  - tres archivos válidos se listan con su nombre, y "Quitar b.png" lo quita;
  - un sexto archivo se rechaza con "Solo puedes añadir 5 archivos.";
  - `text/html`, 0 bytes y 20 971 521 bytes se rechazan con su motivo;
  - 20 971 520 bytes se acepta.
  - Los tests de `IncidentAttachments` siguen en verde, sin tocarlos: prueban que el detalle no cambia.
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: 4 tests de archivos; los tests de `detail/` siguen en verde sin tocarlos (88 en `new/` + `detail/`).

### 4. Envío y subidas
- **Ficheros:**
  - `newIncidentApi.ts`: `create(request)` → `apiFetch<Incident>('/api/v1/incidents', { method: 'POST', body })`, y `toRequest(form)`, que no envía `categoryId` sin categoría y solo envía `accuracyMeters` con GPS.
  - `NewIncidentPage.tsx`: el flujo de las decisiones 6 y 7.
- **Test que lo demuestra:** en `NewIncidentPage.test.tsx`, con MSW guardando los cuerpos:
  - Criterio 8:
    - dos clics rápidos → un solo `POST /incidents`;
    - tres archivos se suben uno a uno, en orden: la segunda subida no empieza hasta que acaba la primera, comprobado con una promesa que retiene el handler;
    - se ven "Subiendo 1 de 3…" y "Subiendo 2 de 3…";
    - al final, la ruta es `/incidents/77`.
  - Criterios 3, 4 y 6 (petición):
    - con mapa, el cuerpo lleva `locationSource: 'MAP'` sin `accuracyMeters`;
    - con GPS, `'GPS'` y `accuracyMeters: 12.4`;
    - con coordenadas, `'MANUAL'` y `latitude: 36.72` (de `36,72`), sin `accuracyMeters`;
    - sin categoría, el cuerpo no lleva `categoryId`.
  - Criterio 9:
    - la segunda subida falla con 413 y la tercera con 422 → el alta se hace una sola vez y se siguen intentando las demás;
    - el resumen dice "Incidencia creada. No se han podido subir: b.png (El archivo supera los 20 MB.), c.mp4 (Elige una imagen JPEG, PNG o un vídeo MP4.)";
    - los campos están deshabilitados y no aparece el `detail` del servidor;
    - "Ver la incidencia" lleva a `/incidents/77`.
    - Lo mismo con 409 y con un 500.
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: tests de envío y subidas; 46 en `new/`.

### 5. Errores de la API
- **Ficheros:**
  - `newIncidentApi.ts`: `fieldOf(violation)`, que lleva cada campo al del formulario:
    - `title`, `description` y `categoryId`, a su campo;
    - `latitude`, `longitude`, `locationSource`, `accuracyMeters` y `accuracyConsistentWithLocationSource`, a la ubicación;
    - cualquier otro, o `null`, al aviso general.
    - También los textos propios (`INVALID_CATEGORY`).
  - `NewIncidentPage.tsx`: el manejo del 422 y de los demás errores con `messageForError`. El formulario se puede volver a enviar.
- **Test que lo demuestra:** en `NewIncidentPage.test.tsx`.
  - Criterio 10:
    - un 422 con `title`, `latitude` y `accuracyConsistentWithLocationSource` muestra textos propios en Título y en Ubicación, sin el `message` del servidor;
    - un `field` desconocido o `null` → `Alert` "Revisa los campos marcados.";
    - 500 → "Ha fallado algo en el servidor."; red → "No hay conexión con el servidor.";
    - después, el botón vuelve a estar disponible.
  - Criterio 2:
    - `INVALID_CATEGORY` → error en Categoría, y las categorías se piden otra vez (contador a 2);
    - si la elegida ya no viene, el desplegable queda en "Sin categoría".
- **Verificar:** `npm run lint && npm run build && npm test`.
- [x] Hecho: 5 tests de errores de la API; 51 en `new/`; suite 350.

### 6. Integración en `routes.tsx`
- **Ficheros:** `app/routes.tsx`: el import de `NewIncidentPage` y la línea `'/incidents/new': <NewIncidentPage />, // P2`. Nada más.
- **Test que lo demuestra:** en `NewIncidentPage.test.tsx`:
  - `renderApp('/incidents/new', 'CITIZEN')` y con `OPERATOR` → el `h1` "Nueva incidencia" y el formulario, sin "En construcción";
  - "Añadir foto o vídeo" está presente (criterio 11).
  - `navigation.test.tsx` sigue en verde sin tocarlo.
  - CI completo: `npm ci && npm run lint && npm run build && npm test`.
- **Verificar:** `npm ci && npm run lint && npm run build && npm test`.
- [x] Hecho: 2 tests de ruta; suite secuencial 38 ficheros / 352 tests en verde; `navigation.test.tsx` en verde sin tocarlo. En paralelo (`npm test`) fallan por tiempo de espera 3 tests ajenos (IncidentActions, IncidentDetailPage, NotificationsPage), igual que antes de esta spec.

### 7. Prueba en el navegador a 360 px (yo, criterio 11)
- Backend con el perfil `dev` y un `JWT_SECRET` aleatorio de un solo uso. Vite en `--host 127.0.0.1 --port 5174`, por el service worker que ocupa el 5173.
- Entrar como `ciudadano@urbanpulse.dev` y abrir `/incidents/new` en un iframe de 360 px.
- Comprobar que no hay desbordamiento horizontal y que los controles miden al menos 48 px.
- Tocar el mapa y crear una incidencia con una foto: termina en su detalle con el archivo.
- Al terminar, paro el backend y Vite por PID. Si no se puede hacer, lo dejo como NO VERIFICADO.
- [x] Hecho: navegador a 360 px (iframe de 360 px, Vite en `127.0.0.1:5174`, backend `dev`): sin desbordamiento horizontal (`scrollWidth` = `clientWidth` = 358), todos los controles propios miden al menos 48 px (solo los de Leaflet, zoom y atribución, miden menos, como en los mapas existentes), teselas cargadas, y alta real con un clic en el mapa y una foto PNG que termina en `/incidents/10` con la foto en el detalle.

### 8. Documentación
- **`CHANGELOG.md`, en `[Unreleased]` → `### Added`:** una entrada como la de la 005. Pantalla "Nueva incidencia" (spec `frontend/006`, RF03–RF05), con:
  - título, categoría opcional y descripción;
  - ubicación por mapa, GPS o coordenadas (con la precisión solo con GPS);
  - hasta 5 fotos o vídeos subidos después del alta, con progreso y resumen si alguno falla;
  - errores por campo con textos propios;
  - y la lista de tipos admitidos movida a `detailApi.ts` (P5).
- **Spec:** pasa a `estado: implementada` al final, tras la verificación. No hay deuda nueva.
- [x] Hecho: entrada en `CHANGELOG.md` → `[Unreleased]` → `Added`; la spec pasa a `implementada`.

## Verificación final

- [x] `cd frontend && npm ci && npm run lint && npm run build && npm test`: lint sin avisos y build OK. `npm test` en paralelo: 362 de 365, con 3 tiempos de espera ajenos a esta spec (IncidentActions, IncidentDetailPage, NotificationsPage), que pasan aislados (45/45). En secuencial (`npx vitest run --no-file-parallelism`): 38 ficheros / 365 tests en verde.
- [x] `spec-verifier`: LISTO, sin hallazgos críticos ni importantes. Sus 5 menores corregidos: `CREATE_ERRORS` sin uso eliminado, la categoría elegida mientras se recarga la lista ya no se pierde, y tests de pantalla para -181 y abc, del marcador del GPS, del envío sin categoría con el catálogo caído y de `fieldOf`.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `NewIncidentPage.test` (vacío, longitudes, `aria-*`)
  - Criterio 2 → `NewIncidentPage.test` (opciones, fallo del catálogo, `INVALID_CATEGORY`)
  - Criterio 3 → `LocationPicker.test` (clic) y `NewIncidentPage.test` (cuerpo `MAP`)
  - Criterio 4 → `LocationPicker.test` (GPS y pérdida de la precisión) y `NewIncidentPage.test` (cuerpo `GPS`)
  - Criterio 5 → `LocationPicker.test` (cuatro casos)
  - Criterio 6 → `LocationPicker.test` y `NewIncidentPage.test` (coma, rango, cuerpo `MANUAL`)
  - Criterio 7 → `NewIncidentPage.test` (archivos)
  - Criterio 8 → `NewIncidentPage.test` (un alta, subidas en orden, progreso, navegación)
  - Criterio 9 → `NewIncidentPage.test` (413, 422, 409 y 500, resumen, "Ver la incidencia")
  - Criterio 10 → `NewIncidentPage.test` (422 por campo, otros errores)
  - Criterio 11 → `LocationPicker.test` (teselas), `NewIncidentPage.test` (ruta y "Añadir foto o vídeo") y el paso 7 (360 px y 48 px)
  - Decisión 1 (P5) → los tests de `IncidentAttachments` sin cambios
- [x] `docs/api/openapi.json`, `workspace.dsl` y los ADR sin cambios.

## ¿Qué haría fallar esto?

- **`accuracyMeters` con `MAP` o `MANUAL` (el backend da 422):** el cuerpo enviado en los criterios 3 y 6, y la pérdida de la precisión en el criterio 4.
- **Doble alta por doble clic o al fallar una subida:** el contador de `POST /incidents` en los criterios 8 y 9.
- **Subidas en paralelo:** el handler que retiene la primera subida (criterio 8).
- **Se muestra el `message` o el `detail` del servidor:** los criterios 9 y 10 comprueban que no aparecen.
- **Se rompe el detalle por el cambio de la constante:** los tests de `IncidentAttachments`.
- **`navigation.test` ya no encuentra "Nueva incidencia":** el título de `Page` es exactamente ese, en la suite completa.
- **Desbordamiento a 360 px o controles de menos de 48 px:** el paso 7. jsdom no mide el diseño.

## Riesgos y notas

- **Fuera de P2 solo cambian** `detailApi.ts` e `IncidentAttachments.tsx` (P5, decisión 1), declarados en el PR con la revisión de P5. No se tocan `features/incidents/list/`, `navigation.test.tsx`, `access.ts`, `ui/`, `lib/` ni el backend.
- **La URL de las teselas y la atribución se repiten** en `LocationPicker`, igual que ya pasa entre `ContextMap` e `IncidentLocation`, porque la spec solo deja importar `MALAGA_CENTER`.
- **No hay progreso por bytes:** `fetch` no lo ofrece, así que el progreso es por archivo ("Subiendo 2 de 3…"), como pide la spec.
- **El nombre `accuracyConsistentWithLocationSource` se deduce** de `FieldError.getField()` y coincide con la spec, aunque ningún test HTTP lo comprueba. El cliente también lleva `accuracyMeters` a la ubicación, y un campo desconocido nunca se pierde: sale en el aviso general.
- **Los tipos generados no se suben;** se generan al ejecutar `npm test` y `npm run build`.
