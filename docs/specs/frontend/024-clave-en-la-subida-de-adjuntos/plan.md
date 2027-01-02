# Plan · 024 · Clave en la subida de adjuntos

Spec: [spec.md](spec.md) · Issue [#457](https://github.com/josejavigb/urbanpulse-/issues/457) (`Closes`)

- Las rutas son relativas a `frontend/`, salvo que se diga otra cosa, y los comandos se lanzan desde ahí, después de `npm ci && npm run generate:api`.
- En cada paso, primero el test en rojo y después el código mínimo.
- `detail/` es `src/features/incidents/detail/`.
- No se tocan el backend, el contrato ni los ADR.

## Pasos

### 1. Tests que reproducen el fallo (criterios 1 a 11)

- **Ficheros:**
  - `detail/attachmentUpload.test.ts`, nuevo: la misma clave al reintentar tras un error de red, otra clave con otro archivo y después de un 201, el 202 como `pending`, la clave caducada y `checkUpload` con cada estado.
  - `detail/IncidentAttachments.test.tsx`: el 202 no dice "Archivo añadido" y "Comprobar" lo confirma; la respuesta perdida y el reintento con la misma clave; la clave después de remontar; el 409 en curso sin "Actualizar incidencia"; la cuota.
  - `detail/useInterventionDraft.test.ts`: la evidencia lleva clave, y tras una respuesta perdida se reintenta con la misma; el 202 queda pendiente y el aviso incierto es solo del comentario.
  - `new/NewIncidentPage.test.tsx`: cada subida lleva clave, y un 202 sale como pendiente.
- **Verificar** (en rojo): `npx vitest run src/features/incidents`

### 2. Cliente con el código de estado

- **Ficheros:** `src/api/client.ts` (Nacho; es un añadido y no cambia `apiFetch`): `apiFetchWithStatus<T>(path, options)` → `{ status, body }`.
- **Test:** `src/api/client.test.ts`, que un 202 devuelve su código y su cuerpo.
- **Verificar:** `npx vitest run src/api/client.test.ts`

### 3. Módulo de subida

- **Ficheros:**
  - `detail/attachmentUpload.ts`, nuevo, con `uploadAttachment` y `checkUpload`. La clave se guarda en un `Map` por huella.
  - `detail/detailApi.ts`: se quita `upload`, y `errorMessage` gana los textos de la cuota, la subida caducada, fallida o no encontrada, y las dos de `IDEMPOTENCY_KEY_*` pensadas para un archivo.
- **Verificar:** `npx vitest run src/features/incidents/detail/attachmentUpload.test.ts`

### 4. Los tres sitios

- **Ficheros:**
  - `detail/IncidentAttachments.tsx`: el aviso de pendiente con "Comprobar", y "Actualizar incidencia" solo con `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`.
  - `detail/useInterventionDraft.ts` y `detail/IncidentIntervention.tsx`: la evidencia pendiente con "Comprobar", y `uncertain` solo para el comentario.
  - `new/NewIncidentPage.tsx`: el 202 en la lista como "pendiente de confirmar".
- **Verificar:** `npx vitest run src/features/incidents`

### 5. Documentación

- `docs/specs/incidents/deuda-tecnica.md`:
  - D-31: la web ya envía la clave. Sigue abierta hasta que el servidor la exija, y anota el límite de la recarga;
  - D-36: resuelta, con las specs `search/016` y `urbancontext/014`;
  - D-16: la errata del ADR-0028.
- `docs/specs/frontend/deuda-tecnica.md`: la D-F4, solo en lo que toca a los archivos.
- `changelog.d/457-attachment-idempotency-key.md`.
- La spec pasa a `implementada`.

### 6. Verificación final, una vez

`npm run lint && npm run build && npm test`. Sin la suite del backend, que no cambia.
