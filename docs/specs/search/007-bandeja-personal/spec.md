---
estado: implementada
modulo: search
rf: [RF07]
autor: Javi
fecha: 2026-11-02
---

# 007 · Bandeja de incidencias del personal

## Objetivo

Permitir al personal consultar y filtrar las incidencias que debe gestionar desde `/inbox`, con una bandeja inicial adecuada a su rol.

## Alcance

- Incluye: API paginada de búsqueda; filtros por estado, categoría, fecha de creación, prioridad, distrito y departamento; pantalla móvil `/inbox` para `OPERATOR`, `TECHNICIAN` y `ADMIN`.
- Fuera de alcance: mapa, búsqueda de texto, exportación, RF08, cambios de estado/asignación y datos de distrito todavía no calculados.
- No modifica RF16 ni la PR #128.

## Criterios de aceptación

1. Dado personal autenticado, cuando consulta la bandeja sin indicar estados, entonces `OPERATOR` recibe incidencias `REPORTED` y `VALIDATED`, `TECHNICIAN` recibe `ASSIGNED` y `ADMIN` puede recibir cualquier estado. Desde la spec `search/017`, el `TECHNICIAN` solo recibe las asignadas ahora a sus departamentos. Si el `OPERATOR` filtra por departamento sin indicar estados, recibe todos los estados: las `REPORTED` y `VALIDATED` todavía no tienen departamento (#445).
2. Dado un filtro explícito de uno o más estados, cuando se consulta la bandeja, entonces esos estados sustituyen el valor inicial por rol y se combinan con los demás filtros.
3. Dadas incidencias que cumplen filtros de estado, categoría, fecha, prioridad, distrito y/o departamento, cuando se combinan filtros, entonces solo se devuelven incidencias que cumplen todos ellos; el departamento corresponde a la asignación vigente. P2 aplica estado, categoría, fecha y prioridad; P3 aplica el departamento mediante ADR-0014; P5 comprueba el distrito solo en el lote acotado de candidatos de P2.
4. Dado un intervalo de fechas, cuando se filtra por fecha de creación, entonces los extremos de fecha son inclusivos y se interpretan en `Europe/Madrid`, incluidos los cambios de horario estacional.
5. Dado un conjunto de resultados que no cambia entre peticiones, cuando se ordena y pagina, entonces se muestran primero las prioridades más altas (`URGENT`, `HIGH`, `MEDIUM`, `LOW`, sin prioridad al final), después las más antiguas y, en empate, el ID ascendente; el cursor no repite ni omite resultados entre páginas. El cursor avanza sobre las incidencias candidatas examinadas por P2, por lo que un lote filtrado por distrito puede producir una página parcial o vacía con token de continuación.
6. Dada una incidencia sin contexto urbano calculado, cuando se filtra por distrito, entonces no coincide con ningún distrito hasta que P5 complete el contexto.
7. Dado un ciudadano, cuando intenta consultar cualquiera de los recursos de la bandeja, entonces recibe 403; sin token recibe 401. El resto de roles no autorizados también recibe 403.
8. Dado un miembro del personal en `/inbox`, cuando carga la pantalla, aplica filtros o avanza de página, entonces ve resultados, estados de carga/vacío/error y controles utilizables en móvil.

## Contrato (ADR-0008)

Ambos endpoints requieren `OPERATOR`, `TECHNICIAN` o `ADMIN`. `statuses` puede repetirse; si se omite, se aplica la bandeja inicial del rol. Los filtros se combinan con AND. Las fechas son `YYYY-MM-DD`; `createdFrom` y `createdTo` son inclusivas en `Europe/Madrid`. `districtId` es el `externalId` del distrito en los datos urbanos.

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/search/incidents` | `OPERATOR`, `TECHNICIAN`, `ADMIN` | `statuses`, `categoryId`, `createdFrom`, `createdTo`, `priority`, `districtId`, `departmentId`, `pageSize`, `pageToken` | 200 `CursorPage<StaffIncidentSummary>` | 400 cursor mal formado, 401, 403, 422 filtros inválidos |
| GET | `/api/v1/search/districts` | `OPERATOR`, `TECHNICIAN`, `ADMIN` | — | 200 `List<DistrictOption>` | 401, 403 |

`pageSize` por defecto es 20 y admite 1–100. El token es opaco. Los filtros de categoría y departamento solo aceptan elementos activos del catálogo; un valor inválido devuelve 422 `VALIDATION_ERROR`. P2 consulta como máximo `pageSize + 1` incidencias candidatas por llamada. P5 recibe como máximo esos mismos IDs para comprobar distrito, nunca la lista completa de incidencias de un distrito. Por ello, al combinar filtros, la página puede contener menos elementos que `pageSize` o quedar vacía aunque tenga `nextPageToken`; el cliente debe permitir continuar cuando hay token. El contexto de distrito se calcula de forma asíncrona; las incidencias sin contexto calculado no coinciden con ningún distrito.

```java
record StaffIncidentSummary(
    Long id, String title, IncidentStatus status, Long categoryId,
    IncidentPriority priority, Instant createdAt, Instant updatedAt
) {}
record DistrictOption(String externalId, String name) {}
```

> **Nota (2026-12-30):** con la spec [`incidents/020`](../../incidents/020-reportes-en-bandeja-y-mapa/spec.md), `StaffIncidentSummary` lleva también `reportCount`, los reportes vigentes de la incidencia.

> **Nota (2027-01-01):** con la spec [`search/019`](../019-departamento-por-lotes/spec.md), el departamento se comprueba en cada lote de candidatos, como el distrito. La bandeja ya no usa `incidentIdsAssignedTo`.

La pantalla reutiliza `GET /api/v1/categories` y `GET /api/v1/departments` para las opciones existentes del catálogo.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno. La búsqueda consulta el contexto persistido por P5; no espera a su evento asíncrono.

## Datos (ADR-0005)

Sin tablas ni columnas nuevas. `search` no persiste copias de incidencias, asignaciones ni contextos.

## Impacto en otros módulos

- **P2 `incidents`:** debe ofrecer a P4 una consulta paginada por estado, categoría, fecha de creación y prioridad, ordenada según esta spec. La prioridad es propiedad de `Incident`; lifecycle solo conserva su historial. Fernando, dueño de P2, debe revisar y acordar la fachada pública.
- **P3 `lifecycle`:** para departamento se usa exclusivamente `AssignmentService.incidentIdsAssignedTo`, conforme a ADR-0014; dueño P3 revisa la integración. Ese método devuelve todos los IDs sin paginar (deuda D-L8), limitación existente que no se amplía al filtro de distrito.
- **P5 `urbancontext`:** se usan dos métodos públicos de `UrbanContextService`: listar el catálogo pequeño de distritos y filtrar un lote acotado de IDs candidatos por distrito. El segundo método solo devuelve coincidencias dentro del lote recibido, no todos los IDs del distrito. No se exponen repositorios ni entidades. Juanjo, dueño de P5, revisa ambos métodos y el ADR-0015 en esta PR.
- **P1 `shared`:** se añade `ValidationDomainException` para conservar el formato `422 VALIDATION_ERROR` con `errors[]` en errores semánticos de filtros, y se actualiza `ApiExceptionHandler` para incluir el campo en la respuesta ProblemDetail.
- **Frontend de P2:** `MyIncidentsPage.test.tsx` se actualiza para comprobar que el personal navega a `/inbox` y carga la bandeja, en lugar del listado ciudadano.
- Se mantiene la comprobación de rol en el servicio de `search`. No hay cambios en entidades ajenas, ciclos ni dependencias inversas.

## Supuestos

- `[CONFIRMADO]` Bandeja inicial: `OPERATOR` → `REPORTED` y `VALIDATED`; `TECHNICIAN` → `ASSIGNED`; `ADMIN` → todos los estados.
- `[CONFIRMADO]` El orden inicial es prioridad descendente y, en empate, las incidencias más antiguas primero.
- `[CONFIRMADO]` El filtro de fecha usa la fecha de creación y límites inclusivos en `Europe/Madrid`.
- `[CONFIRMADO]` Incidencias sin distrito calculado no coinciden con el filtro de distrito.
- `[CONFIRMADO]` La prioridad está en `incidents`; P2 debe ofrecer el filtro junto con estado, categoría y fecha.
- `[CONFIRMADO]` El filtro por departamento queda cubierto por ADR-0014 y mantiene la limitación D-L8.
- `[CONFIRMADO]` El filtro de distrito requiere una nueva dependencia pública P4 → P5 y la revisión de Juanjo.
- `[CONFIRMADO]` La nueva consulta por distrito de P5 debe limitarse a un lote acotado de IDs candidatos; no devolverá todos los IDs de un distrito.
- `[INFERIDO]` Si se especifican estados, reemplazan la bandeja inicial del rol; se permiten varios valores para poder seleccionar más de un estado.
- `[INFERIDO]` El desempate final por ID ascendente proporciona paginación determinista cuando coinciden prioridad y fecha.
- `[INFERIDO]` La prioridad nula se ordena después de las prioridades conocidas.

## Preguntas abiertas

- No quedan preguntas abiertas. ADR-0014 y ADR-0015 están aceptados, y los tests de integración cubren la paginación parcial o vacía con continuación.
