---
estado: implementada
modulo: frontend
rf: [RF06, RF10, RF11, RF12]
autor: Juanjo
fecha: 2026-12-02
---

# 014 · Departamento e historial de prioridad en el detalle

Issue [#205](https://github.com/josejavigb/urbanpulse-/issues/205), pendiente V1-06 del [reparto](../../../reparto.md). Amplía [frontend/004](../004-detalle-de-incidencia/spec.md). 013 está reservado por la PR #265 para la bandeja ciudadana.

Aprobada por Juanjo en la conversación de trabajo del 2026-12-02; plan aprobado por separado el mismo día. Implementación y evidencias en [plan.md](plan.md).

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../../lifecycle/023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia el criterio 3 y el contrato de los dos historiales. El técnico recibe solo la asignación activa y el último cambio de prioridad, y quién hizo cada cambio llega en `actor`, sin ids. La tarjeta se llama "Asignación" y dice también a quién se encargó y quién la empezó. Lo demás de esta spec no cambia.

## Objetivo

Que el personal que ya puede leer una incidencia vea su departamento asignado y los cambios de prioridad con sus motivos, usando las API existentes. Completa esa parte de V1-06 sin rehacer el detalle ni anticipar la normalización o AEMET.

## Alcance

- Incluye: bloque de departamento actual e historial de prioridad paginado en `/incidents/:id`, con carga/error/reintento independientes y refresco tras acciones del personal.
- Fuera: backend, permisos, asignaciones o acciones nuevas, navegación, mapa, rediseño de maquetas, meteorología, fusión de historiales con orden inventado y datos de demostración en producción.
- Estos bloques se montan solo para OPERATOR, TECHNICIAN y ADMIN, una vez obtenido el detalle. El ciudadano conserva su historial de estados y no consulta los historiales protegidos de personal.

## Criterios de aceptación

1. Dado personal autorizado y un detalle cargado, cuando se consulta su asignación más reciente, entonces se muestra el nombre del departamento de la fila activa (`endedAt=null`). Sin fila activa se muestra «Sin departamento asignado»; no se infiere el departamento a partir de la categoría, estado o autor.
2. Dada una asignación con departamento histórico inactivo, cuando se consulta su nombre por ID, entonces se usa el catálogo existente que admite inactivos. Si falla solo el nombre, se conserva «Departamento {id}» con aviso; no se inventa el nombre ni se oculta la incidencia.
3. Dados al menos dos cambios de prioridad, cuando se abre el historial, entonces conserva el orden descendente del servidor y muestra prioridad anterior/nueva, motivo, actor y fecha. Prioridad anterior nula se presenta como «Sin prioridad asignada», no LOW.
4. Dado un cursor posterior, cuando se pulsa «Cargar más», entonces se reutiliza el token opaco y el orden del servidor sin duplicar filas. Al finalizar desaparece la acción. Un historial vacío muestra «Sin cambios de prioridad».
5. Dado un fallo de asignaciones o prioridad, cuando se muestra el error por `ProblemDetail.code`, entonces permite reintentar ese bloque sin ocultar el detalle, las evidencias ni el contexto. Una denegación retira los datos protegidos afectados y no se transforma en un vacío válido. La sesión caducada sigue el tratamiento común de la aplicación.
6. Dado un ciudadano, o una consulta principal denegada/no encontrada, cuando se renderiza o refresca la página, entonces no se lanzan consultas de estos bloques de personal. En cada refresco esperan una respuesta principal satisfactoria antes de volver a consultar; tampoco consultan si falla temporalmente esa validación. No se amplían roles ni permisos del backend desde el cliente.
7. Dados un cambio de incidencia, sesión o refresco posterior a asignar/cambiar prioridad, cuando llega una respuesta anterior, entonces no reemplaza datos vigentes. Los bloques recargan tras la acción y conservan la paginación del servidor en cada nueva consulta.
8. Dada la vista a 360 px y escritorio en ambos temas, cuando se usan los bloques con teclado, entonces hay encabezados/etiquetas y estados accesibles, motivos como texto seguro y botones acordes con los componentes comunes, sin desbordamiento ni dependencia exclusiva del color.

## Contrato (ADR-0008)

No se cambia OpenAPI: todos los contratos están en `develop`.

| Método | Ruta | Rol | Petición | Respuesta | Errores relevantes |
|---|---|---|---|---|---|
| GET | `/api/v1/incidents/{id}/assignments` | OPERATOR, TECHNICIAN, ADMIN | `pageSize=1`; sin recorrer todo el historial para obtener la última asignación | `CursorPageAssignmentResponse`, por `startedAt DESC, id DESC` | 400, 401, 403, 404, 422 |
| GET | `/api/v1/departments/{id}` | Contrato público existente | ID de la asignación activa | `DepartmentResponse`, admite activo o inactivo | 404 y errores comunes |
| GET | `/api/v1/incidents/{id}/priority-changes` | OPERATOR, TECHNICIAN, ADMIN | `pageSize=6`, `pageToken` devuelto por el servidor | `CursorPagePriorityChangeResponse`, por `createdAt DESC, id DESC` | 400 `INVALID_PAGE_TOKEN`, 401, 403, 404, 422 |

Usar los tipos generados `AssignmentResponse`/`PriorityChangeResponse` y el cliente común. Reutilizar `useCursorList`, `ListStatus`, `PriorityBadge`, `detailActorLabel` y formateo existentes. No mezclar páginas de asignaciones o prioridad con el historial de estados. Motivos/actores/fechas vienen del servidor, sin consultas masivas al directorio ni nombres inventados.

## Eventos (ADR-0004)

Ningún evento de dominio nuevo. El refresco se apoya en `onChanged` y la revisión que ya usa el detalle tras las acciones de P3.

## Datos (ADR-0005)

Solo estado de consulta en el cliente. Sin migraciones, tablas, almacenamiento de tokens adicional ni cambios de esquema.

## Impacto en otros módulos

Cambios previstos solo en `frontend/src/features/incidents/detail/` y sus tests. Se consumen las rutas públicas de P3/P1 sin modificar sus módulos ni el panel de acciones del personal. José revisará el consumo de sus datos de asignaciones/prioridad. Preservar el contexto urbano y los comentarios/adjuntos actuales de frontend/004; las restricciones futuras de #192 seguirán imponiéndose en el servidor.

## Supuestos

- [CONFIRMADO] `HistoryRoles.staff()` limita ambos historiales a OPERATOR/TECHNICIAN/ADMIN; el historial de estados tiene otra autorización.
- [CONFIRMADO] `AssignmentResponse` incluye `departmentId`, `startedAt` y `endedAt`; la sustitución de asignación cierra la anterior y crea la nueva. Activa significa no sustituida, incluso si la incidencia está cerrada.
- [CONFIRMADO] `DepartmentQueryService.findById` permite recuperar departamentos activos o inactivos por ID.
- [CONFIRMADO] Prioridad admite anterior nula y devuelve motivo/actor/fecha; los esquemas de ambos cursores ya están en OpenAPI.
- [CONFIRMADO] Las maquetas y ampliaciones visuales completas de #205 no se implementan en esta entrega; solo V1-06 sobre la pantalla existente.

## Preguntas abiertas

Ninguna sobre los contratos existentes. Implementación pendiente de revisión de José en la PR; no presupone su aprobación ni la de nuevas políticas de acceso.
