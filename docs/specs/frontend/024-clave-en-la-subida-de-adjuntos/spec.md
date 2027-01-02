---
estado: implementada
modulo: frontend
rf: [RF05]
autor: Fernando Pinilla Molina
fecha: 2027-01-02
---

# 024 · Clave en la subida de adjuntos

[Issue #457](https://github.com/josejavigb/urbanpulse-/issues/457) · Deuda D-31 de [`incidents`](../../incidents/deuda-tecnica.md) · Backend en la spec [`incidents/016`](../../incidents/016-subida-fiable-de-adjuntos/spec.md), con el [ADR-0026](../../../architecture/adrs/0026-repetir-operaciones-con-idempotency-key.md) y el [ADR-0028](../../../architecture/adrs/0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md)

## Objetivo

Hoy la web sube los adjuntos sin `Idempotency-Key`. Si se pierde la respuesta y la persona vuelve a intentarlo, el archivo se guarda dos veces. El servidor ya admite la clave (spec `incidents/016`): si se repite, devuelve el mismo resultado, y si el resultado es incierto responde 202 `PENDING` y deja consultar cómo terminó.

Esta spec hace que la web envíe la clave en los tres sitios donde se sube un archivo:

- el detalle (`IncidentAttachments`);
- la ficha del técnico (`useInterventionDraft`);
- el alta (`NewIncidentPage`).

También hace que la web distinga un adjunto guardado (201) de uno pendiente (202).

## Lo que hay hoy

- `detailApi.upload` envía el archivo sin cabecera, y `apiFetch` devuelve el cuerpo de cualquier 2xx. Con la clave, un 202 se mostraría como "Archivo añadido".
- `IncidentDetailPage` vuelve a montar `IncidentAttachments` al actualizar (`key={attachments-${revision}}`), así que una clave guardada en el componente se perdería.
- `IncidentAttachments` ofrece "Actualizar incidencia" ante cualquier 409, también cuando el envío anterior sigue en curso.
- No hay textos para `ATTACHMENT_QUOTA_EXCEEDED`, `ATTACHMENT_UPLOAD_EXPIRED`, `ATTACHMENT_UPLOAD_FAILED` ni `ATTACHMENT_UPLOAD_NOT_FOUND`.
- En el alta, si falla una foto, se va al detalle y se vuelve a elegir el archivo.

## Alcance

- **Incluye:** solo el frontend y la documentación.
  - Un módulo, `src/features/incidents/detail/attachmentUpload.ts`, que guarda la clave de cada archivo e interpreta la respuesta. Los tres sitios lo usan, y se quita `detailApi.upload`.
  - `apiFetchWithStatus` en `src/api/client.ts`, para distinguir el 201 del 202 por el código de estado.
  - Los textos de los códigos nuevos y el botón "Comprobar" para un 202.
- **Fuera de alcance:**
  - el backend, el contrato OpenAPI y los ADR: la cabecera sigue siendo opcional en el servidor (D-31);
  - la clave en los comentarios (deuda D-F4);
  - admitir MOV en la web;
  - guardar la clave en `sessionStorage`;
  - cualquier reintento automático: reintenta siempre la persona.

## Diseño

- **`uploadAttachment(incidentId, file)`** envía el archivo con su clave y devuelve `{ kind: 'added', attachment }` con un 201, o `{ kind: 'pending' }` con un 202. Si falla, lanza el `ApiError`.
- **`checkUpload(incidentId, file)`** consulta `GET /api/v1/incidents/{id}/attachment-uploads/{clave}` sin reenviar el archivo:
  - `AVAILABLE` da `added`;
  - `PENDING` da `pending`;
  - `FAILED` y `EXPIRED` dan un `ApiError` con `ATTACHMENT_UPLOAD_FAILED` o `ATTACHMENT_UPLOAD_EXPIRED`.
- **La clave va con el archivo.** Se guarda en memoria, con la huella `incidentId:nombre:tamaño:tipo`. No se usa `lastModified`, que en Android cambia cada vez que se elige el archivo. Como no vive en el componente, sobrevive al remontaje del detalle y al paso del alta al detalle.
  - **Se conserva** ante un error de red, un 5xx, un 503, un 401 (sesión caducada: el servidor no ha hecho nada), `IDEMPOTENCY_KEY_IN_PROGRESS`, un 202 o `FAILED`: el siguiente intento repite la misma subida.
  - **Se borra** con un 201 o `AVAILABLE`, con `ATTACHMENT_UPLOAD_EXPIRED` o `EXPIRED`, con `ATTACHMENT_UPLOAD_NOT_FOUND` e `IDEMPOTENCY_KEY_REUSED`, y ante cualquier otro 4xx salvo el 401 (tipo, tamaño, cuota o incidencia que ya no admite archivos).
  - **Otro archivo tiene otra huella y otra clave.** El mismo archivo después de un éxito también lleva una clave nueva.

## Criterios de aceptación

Cada uno con su test, con la API simulada con MSW.

**La clave**

1. Dado un archivo, cuando se sube, entonces la petición lleva `Idempotency-Key` con un UUID v4.
2. Dada una subida cuya respuesta se pierde (error de red), cuando la persona lo vuelve a intentar con el mismo archivo, entonces se envía la misma clave, y la web no dice que se ha añadido hasta recibir un 201.
3. Dado otro archivo, o el mismo después de un 201, cuando se sube, entonces se envía otra clave.
4. Dado un `409 ATTACHMENT_UPLOAD_EXPIRED`, entonces la web pide volver a intentarlo, y la siguiente subida lleva una clave nueva.

**Respuesta 202**

5. Dado un 202, entonces la web nunca dice "Archivo añadido". En el detalle y en la ficha muestra "Recibido, se está terminando de guardar" y el botón "Comprobar", que llama al `GET`:
   - `AVAILABLE` → "Archivo añadido" y se recarga la lista;
   - `PENDING` → el mismo aviso;
   - `FAILED` → pide volver a intentarlo, con la misma clave;
   - `EXPIRED` o 404 `ATTACHMENT_UPLOAD_NOT_FOUND` → pide volver a subirlo, con una clave nueva.

**Errores**

6. Dado un `409 IDEMPOTENCY_KEY_IN_PROGRESS`, entonces la web dice que el envío anterior sigue en curso, sin "Actualizar incidencia". Ese botón solo sale con `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`.
7. Dado un `422 ATTACHMENT_QUOTA_EXCEEDED`, entonces la web dice que se ha llegado al límite de archivos (por incidencia o por día) y no invita a reintentar.

**Los tres sitios**

8. **Detalle:** dada una subida fallida, cuando se pulsa "Actualizar incidencia" y se elige otra vez el mismo archivo, entonces se envía la misma clave.
9. **Ficha del técnico:** la evidencia lleva clave y cumple los criterios 2 a 7. El comentario sigue sin clave (D-F4): el aviso "Resultado sin confirmar" queda solo para el comentario, no para la evidencia.
10. **Alta:** dada una incidencia creada con una foto cuya subida falla, entonces se muestra qué ha fallado y se va al detalle como hoy; allí, el mismo archivo lleva la misma clave. Un 202 se anota como "pendiente de confirmar", no como fallo ni como subido.
11. Ninguna pantalla repite una subida ni una consulta por su cuenta.

## Supuestos

- `[CONFIRMADO]` El servidor responde como dice la spec `incidents/016`: 201, 202 con `Location`, `GET attachment-uploads/{clave}` y los 409 `IDEMPOTENCY_KEY_REUSED`, `IDEMPOTENCY_KEY_IN_PROGRESS` y `ATTACHMENT_UPLOAD_EXPIRED`.
- `[CONFIRMADO]` `newIdempotencyKey` (`src/lib/idempotencyKey.ts`, PR #451) funciona en el móvil por HTTP.
- `[INFERIDO]` Dos archivos distintos rara vez tienen el mismo nombre, tamaño y tipo. Si pasa (por ejemplo, `image.jpg` en iOS), el servidor responde `IDEMPOTENCY_KEY_REUSED`: se borra la clave, se pide volver a intentarlo y el siguiente intento va con clave nueva.

## Preguntas abiertas

Ninguna. Las decidió Fernando el 2027-01-02:

1. **Alta con una foto fallida:** como hoy. Se enseña qué ha fallado y se va al detalle, donde el mismo archivo reutiliza su clave. No se añade ninguna pantalla al alta.
2. **Respuesta 202:** en el detalle y en la ficha, un aviso de pendiente con "Comprobar" (un `GET`, sin reenviar el archivo) y sin consultas automáticas. En el alta se anota como "pendiente de confirmar" y se va al detalle.
3. **Dónde se guarda la clave:** en memoria. Recargar la página la pierde, así que un reintento después de recargar puede duplicar el archivo. Queda anotado en la D-31.
