# Plan · 023 · Entrega 2: unir desde los posibles duplicados

Spec: [spec.md](spec.md), criterios 17 a 27 · Issue [#390](https://github.com/josejavigb/urbanpulse-/issues/390) (`Closes`) · Va después de la [entrega 1](plan.md)

- Rutas relativas a `frontend/`, salvo que se diga otra cosa. Los comandos se lanzan desde `frontend/`, después de `npm ci && npm run generate:api`.
- En cada paso, primero el test y después el código mínimo. Al terminarlo, `npx tsc -b` y un commit.
- `inbox/` es `src/features/search/inbox/`. **Toda la carpeta es de Javi:** revisa los pasos 2 a 4.

## Antes de empezar

No se empieza hasta que estas tres cosas estén en `develop`:

- [x] La entrega 1
- [x] `POST /api/v1/search/duplicates/{candidateId}:merge` (Javi)
- [x] La deuda D-35 de `incidents` (José): `lifecycle` usa la incidencia vigente en acciones, historiales y avisos

## Pasos

### 1. Comprobar el contrato (criterio 18)

- Ficheros: ninguno, si todo coincide.
- Mirar en `../docs/api/openapi.json` y en la spec de Javi:
  - la ruta, `survivorIncidentId` y la cabecera `Idempotency-Key`;
  - si el cuerpo pide algo más, por ejemplo un motivo;
  - el código del 409 de un candidato rechazado;
  - si la lista de candidatos trae los confirmados sin unir;
  - si la que se queda sigue saliendo en el mapa cuando es la `duplicateIncidentId` del candidato.
- Si algo no coincide con la spec 023, **para**, cámbiala y espera la aprobación.
- Verificar: `npm run generate:api && grep -n ":merge" src/api/generated/api.d.ts`
- [x] Hecho

### 2. La llamada (criterios 18 y 20)

- Ficheros: `inbox/inboxApi.ts` (Javi): `mergeDuplicate(candidateId, survivorIncidentId, key)`, con los tipos generados y la cabecera de la entrega 1.
- Test que lo demuestra: `inbox/inboxApi.test.ts`, nuevo: ruta, cuerpo y cabecera.
- Verificar: `npx vitest run src/features/search/inbox/inboxApi.test.ts`
- [x] Hecho

### 3. Elegir cuál se queda (criterios 17, 20, 21 y 24)

- Ficheros:
  - `inbox/MergeForm.tsx`, nuevo:
    - lee las dos incidencias con `GET /incidents/{id}` y muestra su número, su título y su `StatusBadge`;
    - la elección es un `fieldset` con dos `radio` nativos y ninguno marcado;
    - la clave se crea al abrirlo; el foco va al formulario;
    - los textos de error son los de la spec, y tras `DUPLICATE_CANDIDATE_NOT_MERGEABLE` o `INCIDENT_NOT_FOUND`, «Volver a cargar los candidatos».
  - `../../../lib/idempotencyKey.ts` y `../../incidents/detail/IncidentReports.tsx`: los textos que comparten separar y unir pasan junto a la clave, para no repetirlos.
  - `inbox/inbox.css` (Javi): la elección, con 48 px de alto y una columna a 360 px.
- Test que lo demuestra: `inbox/MergeForm.test.tsx`, nuevo:
  - las dos opciones con su estado y ninguna marcada; sin elegir, lo pide y no llama;
  - si falla la lectura de una, reintentar (con `INCIDENT_NOT_FOUND`, volver a cargar), y «Unir» no está disponible;
  - `it.each` con los cinco 409, los 404 y el fallo de conexión: su texto y la elección conservada;
  - reintentar usa la misma clave, y cerrar y abrir usa otra;
  - tras `DUPLICATE_CANDIDATE_NOT_MERGEABLE` o `INCIDENT_NOT_FOUND`, «Volver a cargar los candidatos» llama a recargar;
  - al enviar, los dos botones están desactivados.
- Verificar: `npx vitest run src/features/search/inbox/MergeForm.test.tsx`
- [x] Hecho

### 4. En la bandeja (criterios 17, 18, 22 y 23)

- Ficheros (Javi):
  - `inbox/DuplicateCandidates.tsx`:
    - «Unir» en cada candidato pendiente o recién confirmado, con `aria-label` «Unir con la incidencia 101». Es el botón principal; «Confirmar duplicado» pasa a secundario;
    - al unir, vuelve a pedir los candidatos, porque otros pueden haber quedado obsoletos, y avisa a la bandeja.
  - `inbox/InboxPage.tsx`: quita la absorbida de la lista, sin pedirla otra vez, y muestra «Incidencias unidas.» con el enlace, en una región `aria-live` encima de la lista. El mensaje se va al cambiar los filtros.
- Test que lo demuestra: `inbox/MergeDuplicate.test.tsx`, nuevo, con `renderApp('/inbox', 'OPERATOR')`:
  - se queda la relacionada: desaparece la tarjeta desde la que se unió y se lee el mensaje con su enlace;
  - se queda la de la tarjeta: sigue en la lista y sus candidatos se vuelven a pedir;
  - los filtros de la URL y la segunda página cargada se conservan;
  - confirmado, todavía ofrece «Unir»; rechazado, no;
  - mientras se envía, no se puede ocultar el panel, que cerraría el formulario (criterio 24);
  - con una incidencia que ya no existe, al abrir y al enviar, recargar deja «No hay candidatos pendientes para esta incidencia.»;
  - tras `DUPLICATE_CANDIDATE_NOT_MERGEABLE`, «Volver a cargar los candidatos» los pide otra vez y cierra el formulario;
  - `TECHNICIAN` y `ADMIN` no ven «Unir».
  - `inbox/InboxPage.test.tsx` (Javi) sigue en verde sin cambios.
- Verificar: `npx vitest run src/features/search/inbox`
- [x] Hecho

### 4 bis. El número de reportes en la bandeja (criterios 25 y 27)

- Ficheros (Javi): `inbox/InboxPage.tsx`: «· 2 reportes» al final de la línea de la categoría y la fecha; al unir, la superviviente, buscada por su id, toma el `reportCount` de la respuesta. El texto «N reportes», en `../../../lib/format.ts`, que comparte con el mapa.
- Test que lo demuestra:
  - `inbox/InboxPage.test.tsx`, un caso nuevo: «1 reporte» y «2 reportes», cada uno en su incidencia;
  - `inbox/MergeDuplicate.test.tsx`, quedándose la de la tarjeta y quedándose la relacionada, las dos en la lista: la superviviente pasa de «1 reporte» a «2 reportes» sin volver a pedir la lista.
- Verificar: `npx vitest run src/features/search/inbox`
- [x] Hecho

### 4 ter. El número de reportes en el mapa (criterio 26)

Con #401 ya en `develop`, el mapa y su lista están en `MapExplorer`, que usan `/map` y el panel.

- Ficheros (Javi): `map/MapExplorer.tsx`: «· 2 reportes» en cada elemento de la lista y en la tarjeta de la seleccionada.
- Test que lo demuestra: `map/MapPage.test.tsx`, un caso nuevo: la lista y la tarjeta con «1 reporte» y «2 reportes».
- Verificar: `npx vitest run src/features/search/map`
- [x] Hecho

### 5. Prueba real y en el móvil (criterios 15, 16, 18 y 19)

- Ficheros: `../docs/specs/frontend/023-unir-y-separar-reportes/verificacion.md`.
- Comprobar, con el backend real y dos ciudadanos:
  - dos altas cercanas crean el candidato; se unen y la bandeja y el mapa muestran una sola, con «2 reportes», con las dos elecciones posibles;
  - el detalle enseña los reportes de los dos, y separar uno lo devuelve a su incidencia;
  - cada ciudadano abre su URL de siempre, ve solo lo suyo y recibe los avisos de su reporte;
  - las dos ya asignadas: 409 con su explicación;
  - las mismas medidas, temas, teclado y móvil que en la entrega 1.
- [x] Hecho

### 6. Documentos y cierre

- Ficheros, en `../docs/` y la raíz:
  - `specs/frontend/009-gestion-de-duplicados-en-bandeja/spec.md` (Javi): una nota que enlaza esta spec, porque dejaba fuera la unión;
  - `specs/frontend/deuda-tecnica.md`: si la lista sigue sin traer los confirmados, una entrada con ese límite (decisión 9);
  - `spec.md`, a `implementada`; este plan, marcado; y `changelog.d/390-merge-duplicates-screen.md`, con `### Added`. `CHANGELOG.md` no se edita (`changelog.d/README.md`).
- Verificar, en la raíz: `git diff origin/develop -- CHANGELOG.md`, sin resultados
- [x] Hecho

## Verificación final

- [x] `npm run lint && npm run build && npm test` en verde (2027-01-01): lint sin errores, build correcto y `Test Files 82 passed (82)`, `Tests 1049 passed (1049)`. Después, un arreglo en `inbox/` para el criterio 24, repetidos solo sus tests (62 en verde) y `tsc -b`
- [x] Cada criterio tiene su test:
  - 17, 20 y 21 → `MergeForm.test.tsx`
  - 18 → `inboxApi.test.ts` y `MergeDuplicate.test.tsx`
  - 19 → `IncidentReports.test.tsx` (entrega 1) y prueba a mano
  - 22 y 23 → `MergeDuplicate.test.tsx`
  - 24 → `MergeForm.test.tsx` y prueba a mano
  - 25 → `InboxPage.test.tsx`
  - 26 → `MapPage.test.tsx`
  - 27 → `MergeDuplicate.test.tsx`
- [ ] Los cinco criterios de la issue #390, comprobados: faltan el móvil de verdad y el CI de la PR
- [ ] Revisión de Javi

## ¿Qué haría fallar esto?

- La tarjeta que desaparece se lleva el mensaje → test con la relacionada como superviviente (paso 4).
- La que se queda no sale en el mapa → paso 1, y prueba a mano con las dos elecciones (paso 5).
- Las dos cambian de estado mientras se elige → 409 explicado y elección conservada (paso 3).
- `:merge` entra antes que la deuda D-35 → condición de «Antes de empezar».
