# Plan · 023 · Entrega 1: ver los reportes y separar uno

Spec: [spec.md](spec.md), criterios 1 a 16 · Issue [#390](https://github.com/josejavigb/urbanpulse-/issues/390) (`Refs`) · La entrega 2 tiene su [plan](plan-entrega-2.md)

- Rutas relativas a `frontend/`, salvo que se diga otra cosa. Los comandos se lanzan desde `frontend/`, después de `npm ci && npm run generate:api`.
- En cada paso, primero el test y después el código mínimo. Al terminarlo, `npx tsc -b` y un commit.
- `detail/` es `src/features/incidents/detail/`. Entre paréntesis, el dueño de los ficheros que no son de Fernando.
- No se toca el backend, el contrato ni la bandeja.

## Pasos

### 1. Cabeceras y clave de idempotencia (criterios 11 y 16)

- Ficheros:
  - `src/api/client.ts` (Nacho): `Options` gana `headers`, opcional. `Authorization`, `Accept` y `Content-Type` los sigue poniendo el cliente y no se pueden pisar.
  - `src/lib/idempotencyKey.ts`, nuevo: un UUID v4 con `crypto.getRandomValues`. `crypto.randomUUID` no existe en una página por HTTP que no sea `localhost`, y así se prueba en el móvil.
- Test que lo demuestra:
  - `src/api/client.test.ts`: la cabecera llega, y el token no se puede pisar.
  - `src/lib/idempotencyKey.test.ts`, nuevo: formato UUID v4, dos claves distintas y funciona sin `crypto.randomUUID`.
- Verificar: `npx vitest run src/api/client.test.ts src/lib/idempotencyKey.test.ts`
- [x] Hecho

### 2. Número y lista de reportes (criterios 1 a 5)

- Ficheros:
  - `detail/detailApi.ts` (Juanjo): el tipo `Report`, desde `IncidentReportResponse`.
  - `detail/IncidentReports.tsx`, nuevo: la tarjeta «Reportes (N)», con `useCursorList` (`pageSize` 100) y `ListStatus`. No pinta nada si no hay al menos dos.
  - `detail/IncidentDetailPage.tsx` (Juanjo): el número junto a la categoría y la fecha, si `reportCount` no es nulo; y la tarjeta antes de «Fotos y vídeos», solo para el personal.
  - `detail/incident-detail.css` (Juanjo): la lista, con las variables `--up-*`.
- **Dónde se monta:** fuera del bloque `staffReady`, que se desmonta al actualizar, y sin `key={revision}`. La `key` con la revisión va dentro, solo en la lista. Si no, el paso 6 perdería el motivo escrito.
- Test que lo demuestra: `detail/IncidentReports.test.tsx`, nuevo, con `renderApp('/incidents/42', rol)`:
  - los tres roles del personal ven el número y los dos reportes en su orden, con dirección o coordenadas y sin ids de usuario;
  - con un reporte, «1 reporte» y ninguna petición a `/reports`;
  - el ciudadano no ve nada y no se pide la lista;
  - segunda página, error con «Reintentar reportes» y el resto del detalle a la vista.
- Verificar: `npx vitest run src/features/incidents/detail`
- [x] Hecho

### 3. Quién escribió cada comentario (criterio 6)

- Ficheros (Juanjo):
  - `detail/detailActorLabel.ts`: recibe los ids conocidos y si están todos, en lugar de un solo `reporterId`.
  - `detail/IncidentComments.tsx` y `detail/IncidentHistory.tsx`: pasan ese dato.
  - `detail/IncidentDetailPage.tsx`: guarda los ids que le da `IncidentReports` al cargar la lista. Con un reporte, o para el ciudadano, basta con `incident.reporterId` y están todos.
- Test que lo demuestra:
  - `detail/detailActorLabel.test.ts`, nuevo: tú, un reportante, otro reportante, personal, sistema y desconocido con la lista a medias.
  - `detail/IncidentReports.test.tsx`: los comentarios de Ana y de Luis dicen «Persona que reportó» y el del operador, «Personal»; si la lista falla, el de Luis dice «Personal o persona que reportó».
- Verificar: `npx vitest run src/features/incidents/detail`
- [x] Hecho

### 4. «Lo verán todas las personas que la hayan reportado» (criterio 14)

- Ficheros:
  - `src/features/lifecycle/readers.ts` (José): el texto de `reporter`.
  - `../docs/specs/lifecycle/027-rechazar-devolver-y-cerrar/spec.md` (José): una nota en la decisión 11 que enlaza esta spec. La tabla no se reescribe.
- Test que lo demuestra: cambian porque cambia el texto que se espera, y siguen comprobando lo mismo:
  - `src/features/lifecycle/StaffActionPanel.test.tsx` (José), cuatro casos;
  - `detail/IncidentActions.test.tsx` y `detail/IncidentIntervention.test.tsx` (Juanjo), un caso y dos comprobaciones.
- Verificar: `npx vitest run src/features/lifecycle src/features/incidents/detail` y `grep -rn "quien la reportó" src`, sin resultados
- [x] Hecho

### 5. El formulario del motivo, reutilizable al separar (criterios 8 y 10)

- Ficheros (José):
  - `src/features/lifecycle/ReasonForm.tsx`: `maxLength` opcional, 2000 por defecto.
  - `src/features/lifecycle/lifecycleMessages.ts`: `INCIDENT_NOT_SPLITTABLE`, `REPORT_NOT_FOUND` e `IDEMPOTENCY_KEY_REUSED` entran en `STALE_INCIDENT_CODES`, para que ofrezcan «Actualizar incidencia».
- Test que lo demuestra: `src/features/lifecycle/ReasonForm.test.tsx`, nuevo:
  - «0 / 2000» por defecto y «0 / 500» con `maxLength`;
  - con cada uno de los tres códigos aparece el botón y el motivo sigue escrito; con `IDEMPOTENCY_KEY_IN_PROGRESS`, no aparece.
- Verificar: `npx vitest run src/features/lifecycle`
- [x] Hecho

### 6. Separar (criterios 7 a 13)

- Ficheros:
  - `detail/detailApi.ts` (Juanjo): `split(incidentId, reportId, reason, key)`.
  - `detail/IncidentReports.tsx`:
    - «Separar reporte» en cada uno, con `aria-label` «Separar reporte 102», que contiene el texto visible, según la decisión 2;
    - `ReasonForm` debajo de la lista, con los textos de la spec, la clave creada al abrirlo y el foco en el contenedor;
    - el resultado, con el enlace a la incidencia nueva, en una región `aria-live`.
  - La tarjeta sigue a la vista mientras haya un formulario abierto o un resultado, aunque quede un solo reporte.
- Test que lo demuestra: `detail/IncidentReports.test.tsx`:
  - se envían `reportId`, `reason` y la cabecera; después, el mensaje, el enlace y el detalle actualizado con un reporte;
  - sin motivo, ninguna petición;
  - `it.each` con los cuatro 409, los dos 404 y el fallo de conexión: su texto, si lleva el botón y el motivo escrito;
  - tras un 409, «Actualizar incidencia» recarga y conserva el motivo;
  - reintentar usa la misma clave, y cerrar y abrir usa otra;
  - `TECHNICIAN`, `ADMIN`, `CLOSED` y `REJECTED`, sin botón; `RESOLVED`, con botón;
  - al abrir, el foco está en el formulario; al enviar, los dos botones están desactivados.
- Verificar: `npx vitest run src/features/incidents/detail src/features/lifecycle`
- [x] Hecho

### 7. Prueba real y en el móvil (criterios 9, 15 y 16)

- Ficheros: `../docs/specs/frontend/023-unir-y-separar-reportes/verificacion.md`, con lo probado y las capturas.
- Datos: `:merge` todavía no tiene endpoint, así que la unión se prepara por SQL. **Solo en una base local de desarrollo**, con dos altas de dos ciudadanos distintos y sin asignar. Con los ids 101 y 102, en `docker compose exec postgres psql -U urbanpulse urbanpulse`:

  ```sql
  begin;
  update reports set incident_id = 101 where incident_id = 102;
  update attachments set incident_id = 101 where incident_id = 102 and report_id is not null;
  update comments set incident_id = 101 where incident_id = 102 and report_id is not null;
  update incidents set merged_into_id = 101 where id = 102;
  commit;
  ```

- Comprobar:
  - el operador ve los dos reportes, separa el 102 y abre la incidencia nueva; sus fotos y comentarios se han ido con ella;
  - Luis sigue abriendo `/incidents/102`, y Ana, `/incidents/101`;
  - el técnico y el administrador ven los reportes sin el botón;
  - 320, 360, 390, 768 y 1366 px, en los dos temas, solo con el teclado, y con un título de 200 caracteres sin espacios;
  - en un móvil de verdad, por `http://<ip-del-ordenador>:5173` (`npm run dev -- --host`).
- **Sin probar todavía:** el historial y los avisos de los ciudadanos tras separar, que dependen de la deuda D-35 (José).
- [x] Hecho, salvo la prueba en un móvil de verdad, que queda pendiente ([verificacion.md](verificacion.md))

### 8. Documentos

- Ficheros, en `../docs/` y la raíz:
  - `specs/frontend/deuda-tecnica.md`: dos entradas nuevas: la web decide con el estado y el número de reportes si ofrece separar (decisión 2), y con un solo reporte no reconoce a otro reportante (criterio 6). `D-F5` ya la usa la rama del panel: comprueba el siguiente número libre;
  - `specs/frontend/023-unir-y-separar-reportes/`: este plan con sus pasos marcados. La spec sigue en `aprobada` hasta la entrega 2;
  - `CHANGELOG.md`: entradas en `[Unreleased]`, en *Added* y en *Changed* (el texto de la decisión 6).
- Verificar, en la raíz: `git diff origin/develop -- CHANGELOG.md | grep '^-[^-]'`, sin resultados
- [x] Hecho

## Verificación final

- [x] `npm run lint && npm run build && npm test` en verde (2026-12-28: lint sin errores, build correcto, `Test Files 77 passed (77)`, `Tests 991 passed (991)`)
- [x] Cada criterio tiene su test:
  - 1 a 5 → `IncidentReports.test.tsx`
  - 6 → `detailActorLabel.test.ts` e `IncidentReports.test.tsx`
  - 7 a 13 → `IncidentReports.test.tsx` y `ReasonForm.test.tsx`
  - 14 → `StaffActionPanel.test.tsx`, `IncidentActions.test.tsx` e `IncidentIntervention.test.tsx`
  - 15 → prueba a mano, `verificacion.md`
  - 16 → `idempotencyKey.test.ts` y prueba a mano
- [x] `docs/api/openapi.json` no cambia, ni nada fuera de `frontend/`, `docs/` y `CHANGELOG.md`
- [ ] Revisiones pedidas: José (pasos 4 y 5), Juanjo (`detail/`) y Nacho (`client.ts`)

El backend no cambia, así que no hace falta `./mvnw verify` en local: lo ejecuta el CI.

## ¿Qué haría fallar esto?

- Actualizar desmonta el formulario y se pierde el motivo → test del 409 con «Actualizar incidencia» (paso 6).
- Cada reintento lleva otra clave y se separa dos veces → test de la misma clave (paso 6).
- El mensaje de éxito desaparece al quedar un solo reporte → test del resultado con `reportCount: 1` (paso 6).
- Otro reportante sale como «Personal» → tests del paso 3.
- La clave no se puede crear en el móvil por HTTP → test sin `randomUUID` (paso 1) y prueba a mano (paso 7).
