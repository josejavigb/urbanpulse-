---
estado: implementada
modulo: frontend
rf: [RF16]
autor: Javi
fecha: 2026-11-06
---

# 009 · Gestión de duplicados desde la bandeja del operador

Issue: #177

## Objetivo

Permitir al operador revisar desde la bandeja las incidencias que el backend ha marcado como posibles duplicados y confirmar o rechazar cada candidato sin usar Swagger.

## Alcance

- Incluye: consulta bajo demanda de candidatos automáticos para una incidencia de la bandeja; presentación de la incidencia relacionada y la similitud; acciones para confirmar o rechazar candidatos pendientes; estados de carga, error y resultado.
- Fuera de alcance: detección o persistencia de candidatos, cambios en el backend o en el contrato de la API, fusión de incidencias y borrado físico de candidatos.
- La fusión llegó después, con la [spec `frontend/023`](../023-unir-y-separar-reportes/spec.md): la bandeja une las dos incidencias de un candidato.
- Rechazar conserva el candidato en el backend con estado `REJECTED`; no lo elimina físicamente.

## Criterios de aceptación

1. Dado un usuario con rol `OPERATOR` en `/inbox`, cuando abre los candidatos de una incidencia, entonces el frontend consulta los candidatos automáticos de esa incidencia y muestra los pendientes con el identificador de la incidencia relacionada y su similitud, permitiendo avanzar por las páginas disponibles.
2. Dada una incidencia sin candidatos pendientes, cuando el operador abre su sección de duplicados, entonces se muestra un estado vacío claro y no un error.
3. Dado un candidato pendiente, cuando el operador lo confirma, entonces se invoca la acción existente de confirmación, se muestra el resultado y no vuelve a ofrecerse como pendiente.
4. Dado un candidato pendiente, cuando el operador lo rechaza, entonces se invoca la acción existente de rechazo, se conserva en backend con estado `REJECTED`, se muestra el resultado y no vuelve a ofrecerse como pendiente.
5. Dado un error al consultar o decidir un candidato, cuando falla la petición, entonces el frontend muestra un mensaje comprensible y no presenta la operación como completada; los errores recuperables permiten reintentar.
6. Dado un usuario con rol `TECHNICIAN`, `ADMIN` o `CITIZEN`, cuando abre una bandeja o ruta donde la sección no está disponible para su rol, entonces el frontend no consulta ni ofrece acciones de gestión de candidatos.

## Contrato de API existente (ADR-0008)

No se modifica el contrato. Las llamadas requieren el rol `OPERATOR`:

| Método | Ruta | Petición | Respuesta | Errores |
|---|---|---|---|---|
| GET | `/api/v1/search/duplicate-candidates/{incidentId}` | `pageToken` opcional; `pageSize` predeterminado 20, máximo 100 | `CursorPage<DuplicateCandidateResponse>` con candidatos automáticos pendientes | 401, 403, 404, 422 |
| POST | `/api/v1/search/duplicates/{id}:confirm` | `DuplicateDecisionRequest` | `DuplicateCandidateResponse` decidido como `CONFIRMED` | 401, 403, 404, 409, 422 |
| POST | `/api/v1/search/duplicates/{id}:reject` | `DuplicateDecisionRequest` | `DuplicateCandidateResponse` decidido como `REJECTED` | 401, 403, 404, 409, 422 |

Se usan los tipos generados desde `docs/api/openapi.json`. La petición de decisión admite `reason` opcional, con un máximo de 500 caracteres; esta funcionalidad no añade un campo de motivo.

## Eventos y datos

- Eventos: ninguno.
- Datos: ninguno; no se modifica el backend ni la base de datos.

## Impacto en otros módulos

- **`search` (P4):** se consumen sus endpoints existentes; no se accede a sus entidades ni repositorios.
- **`frontend`:** la gestión se presenta en `/inbox` y solo se habilita para `OPERATOR`, ya que el servicio backend exige exactamente ese rol.

## Supuestos

- `[CONFIRMADO]` La detección automática persiste candidatos pendientes y expone la consulta y las acciones de confirmar/rechazar mediante la API existente (specs `search/005` y `search/006`).
- `[CONFIRMADO]` Rechazar significa marcar como `REJECTED`; no se borra el registro.
- `[CONFIRMADO]` El operador también puede confirmar candidatos; confirmar no fusiona incidencias.
- `[INFERIDO]` Los candidatos se consultan bajo demanda desde cada incidencia de la bandeja para evitar lanzar una petición por cada incidencia al cargar o paginar la lista.
- `[INFERIDO]` Se muestra el ID de la incidencia relacionada y un enlace a su detalle; no se requiere otro endpoint para obtener datos de presentación.

## Preguntas abiertas

- Ninguna.
