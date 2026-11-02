---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend
rf: [RF03, RF04, RF05]
autor: Fernando
fecha: 2026-11-02
---

# 006 · Nueva incidencia

Issue: #145

## Objetivo

`/incidents/new` muestra el hueco "En construcción", así que nadie puede registrar una incidencia desde la web. Es el flujo principal del MVP y de la demo.

Esta spec sustituye ese hueco (de P2, spec `frontend/001`) por el formulario de alta: título, categoría opcional, descripción, ubicación (mapa, GPS o coordenadas) y fotos o vídeos. Al terminar, la persona va al detalle de la incidencia (spec `frontend/004`).

## Alcance

- Incluye, en `frontend/src/features/incidents/new/`:
  - El formulario, con validación en el navegador y los errores de la API en su campo.
  - `LocationPicker`: tocar el mapa, usar el GPS o escribir las coordenadas.
  - La selección de hasta 5 fotos o vídeos y su subida después de crear la incidencia.
  - La pantalla en la ruta `/incidents/new` de `frontend/src/app/routes.tsx`.
- Fuera de alcance:
  - La dirección postal (`normalizedAddress`): no hay geocodificador en la v1 (deuda D-05 de `incidents`).
  - Guardar un borrador o avisar al salir con datos sin enviar.
  - Comprimir o recortar imágenes en el navegador.
  - Cambios en el backend.

## Ruta

| Ruta | Pantalla | Roles | Dueño |
|---|---|---|---|
| `/incidents/new` | Nueva incidencia | todos | P2 (esta spec) |

Ya está en `frontend/src/app/access.ts` (todos los roles) y en la barra inferior ("Nueva"). Esta spec solo cambia su pantalla en `routes.tsx`. La ruta fija `/incidents/new` ya tiene prioridad sobre `/incidents/:id` (`canAccess`).

## Contrato (ADR-0008)

Ya existe en `docs/api/openapi.json`; no se cambia.

| Método | Ruta | Token | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/categories` | No | — | 200 `CategoryResponse[]` (solo activas) | — |
| POST | `/api/v1/incidents` | Sí | `IncidentCreateRequest` (JSON) | 201 `IncidentResponse` + `Location` | 401, 422 `VALIDATION_ERROR` con `errors[]`, 422 `INVALID_CATEGORY` |
| POST | `/api/v1/incidents/{id}/attachments` | Sí | `multipart/form-data`, campo `file` | 201 `AttachmentResponse` | 401, 404, 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`, 413 `PAYLOAD_TOO_LARGE`, 422 `ATTACHMENT_TYPE_NOT_ALLOWED` |

Reglas de `IncidentCreateRequest`, que el navegador también comprueba:

| Campo | Regla |
|---|---|
| `title` | Obligatorio, no vacío, hasta 200 caracteres. |
| `description` | Opcional, hasta 5000 caracteres. |
| `categoryId` | Opcional; si llega, una categoría activa (spec `incidents/009`). |
| `latitude` / `longitude` | Obligatorias, entre −90 y 90 / entre −180 y 180. |
| `locationSource` | Obligatorio: `GPS`, `MAP` o `MANUAL`. |
| `accuracyMeters` | Solo con `GPS` (≥ 0); nula con `MAP` y `MANUAL` (`LocationSource.accepts`). Si no casa, el 422 trae la violación `accuracyConsistentWithLocationSource`, que se muestra en la ubicación. |

Adjuntos: JPEG, PNG o MP4, de hasta 20 MiB cada uno. En bytes: 20 × 1024 × 1024 = 20 971 520. Es el mismo límite que el detalle.

## Diseño

- `NewIncidentPage.tsx`: la página, dentro de `Page` con el título "Nueva incidencia" y el botón de volver. Usa `TextField` (`multiline` para la descripción), `SelectField`, `Button`, `Card` y `Alert`.
- `LocationPicker.tsx`:
  - mapa `react-leaflet` con teselas de OpenStreetMap y su atribución, centrado en `MALAGA_CENTER`, importado de `features/urbancontext/map-settings.ts` sin moverlo;
  - el punto se dibuja con `CircleMarker`, como `ContextMap`, para no depender de los iconos de Leaflet;
  - el botón "Usar mi ubicación (GPS)";
  - los campos "Latitud" y "Longitud", que admiten la coma decimal;
  - una línea con el origen elegido: "Origen: Mapa / GPS (± N m) / Coordenadas".
- `newIncidentApi.ts`: crear la incidencia y los textos de error propios. La subida reutiliza `detailApi.upload`.
- La ubicación es un único estado `{ latitude, longitude, source, accuracyMeters? }`:
  - tocar el mapa pone `MAP` sin precisión;
  - el GPS pone `GPS` con `coords.accuracy`;
  - editar las coordenadas pone `MANUAL` sin precisión.

  Así `accuracyMeters` solo llega con `GPS`.
- No hay ubicación por defecto: el centro de Málaga es solo la vista inicial del mapa. Sin un punto marcado no se puede enviar.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library + MSW). El mapa (`react-leaflet`) y `navigator.geolocation` van simulados, como en `ContextMap.test.tsx`.

1. **Validación.** **Dado** el formulario vacío, **cuando** se pulsa "Enviar incidencia", **entonces** no se llama a la API y se marcan el título y la ubicación. Lo mismo pasa con un título de más de 200 caracteres o una descripción de más de 5000. Los errores se asocian a su campo (`aria-invalid`, `aria-describedby`).
2. **Categorías.** El desplegable muestra las activas de `GET /api/v1/categories` y "Sin categoría" (la opción por defecto, que no envía `categoryId`). Si el catálogo falla, se puede enviar sin categoría y se muestra un aviso. Un 422 `INVALID_CATEGORY` se muestra en el campo y vuelve a pedir las categorías.
3. **Mapa.** **Dado** el mapa, **cuando** la persona lo toca, **entonces** el punto se mueve allí, el origen pasa a "Mapa" y la petición lleva `locationSource: "MAP"` sin `accuracyMeters`.
4. **GPS concedido.** **Dado** el permiso concedido, **cuando** se pulsa "Usar mi ubicación (GPS)", **entonces** el punto y las coordenadas toman la posición, el origen pasa a "GPS (± N m)" y la petición lleva `locationSource: "GPS"` y `accuracyMeters`. Si después se toca el mapa o se editan las coordenadas, la precisión desaparece.
5. **GPS no disponible.** **Dado** el permiso denegado, un tiempo de espera agotado o un navegador sin geolocalización o sin contexto seguro (HTTPS fuera de `localhost`), **entonces** se muestra un aviso con texto propio y se puede seguir con el mapa o las coordenadas.
6. **Coordenadas a mano.** Unas coordenadas válidas (con punto o coma decimal) mueven el punto y la petición lleva `locationSource: "MANUAL"` sin `accuracyMeters`. Fuera de rango (latitud fuera de −90..90 o longitud fuera de −180..180), o no numéricas, se marcan como error y no se envía nada.
7. **Archivos.** Se pueden elegir hasta 5; se listan con su nombre y se pueden quitar uno a uno. Se rechaza con su motivo, antes de enviar:
   - un sexto archivo;
   - un archivo que no sea JPEG, PNG o MP4;
   - un archivo de 0 bytes o de más de 20 971 520 bytes.
8. **Envío sin fallos.** **Dado** un formulario válido, **cuando** se envía:
   - se llama una sola vez a `POST /api/v1/incidents`, aunque se pulse varias veces;
   - después se sube cada archivo, uno a uno, con un progreso visible ("Subiendo 2 de 3…");
   - si todo va bien, se va a `/incidents/{id}`.
9. **Fallo de una subida.** **Dado** que la incidencia se ha creado pero alguna subida falla (413, 422, 409 u otro error), **entonces**:
   - no se vuelve a crear la incidencia;
   - la pantalla se queda con el formulario bloqueado y un resumen: "Incidencia creada. No se han podido subir: <nombre> (<motivo>)…";
   - hay un botón "Ver la incidencia" que lleva a `/incidents/{id}`, donde se pueden volver a añadir los archivos.
10. **Errores de la API.** **Dado** un 422 `VALIDATION_ERROR`, cada violación de `errors[]` se muestra en su campo con texto propio (nunca el `message` del servidor). `latitude`, `longitude`, `locationSource` y `accuracyConsistentWithLocationSource` van a la ubicación. Cualquier otro error sale con `messageForError`.
11. **Maqueta.** **Dada** `docs/frontend/guia-visual/05-nueva-incidencia.png`, la pantalla funciona a 360 px sin desbordarse, con los tokens `--up-*` y controles de al menos 48 px. Si las teselas no cargan, se muestra un aviso y se pueden escribir las coordenadas. El botón de archivos dice "Añadir foto o vídeo".

## Eventos (ADR-0004)

Ninguno en el cliente. Al crear la incidencia, el backend publica `IncidentCreated`, como ya hace hoy.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **P5 (`features/urbancontext/map-settings.ts`):** solo se importa `MALAGA_CENTER`; no se mueve ni se cambia.
- **P5 (`features/incidents/detail/`):** se reutilizan `detailApi.upload` y el tipo `Category`. Si la lista de tipos admitidos de `IncidentAttachments.tsx` no está exportada, se exporta en vez de copiarla. Es un cambio de una línea, que se declara en el plan para que P5 lo revise.
- **P1 y P3:** ninguno.

## Decisiones

1. **Varios archivos, subidos uno a uno después de crear la incidencia, e ir al detalle al terminar** (2026-11-02, issue #145).
2. **Si alguna subida falla**, la pantalla muestra el resumen y el botón "Ver la incidencia", sin tocar el detalle de P5 (2026-11-02).
3. **Como máximo 5 archivos por alta:** las subidas van una a una y en el detalle se pueden añadir más (2026-11-02).
4. **Las coordenadas fuera de Málaga se aceptan sin aviso**, igual que el backend (2026-11-02).

## Supuestos

- `[CONFIRMADO]` Las reglas de `IncidentCreateRequest` y `LocationSource.accepts` (la precisión solo con GPS) están en el backend (spec `incidents/003`).
- `[CONFIRMADO]` La skill `frontend-feature` pide el mapa o las coordenadas escritas, con el GPS como punto de partida, y contemplar el permiso denegado y el HTTPS.
- `[CONFIRMADO]` Solo se usa `MALAGA_CENTER` de P5: `AGENTS.md` no permite reorganizar código de otro bloque.
- `[INFERIDO]` El backend no limita las coordenadas a Málaga; el navegador solo comprueba los mismos rangos que la API.

## Preguntas abiertas

Ninguna.
