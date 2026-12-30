---
estado: implementada
modulo: search
rf: [RF08]
autor: Juanjo
fecha: 2026-11-15
---

# 008 · Mapa de incidencias: consulta geográfica

Issue: [#180](https://github.com/josejavigb/urbanpulse-/issues/180).
Plan: [plan.md](plan.md).

## Objetivo

Permitir que el personal obtenga en una petición una selección acotada de incidencias dentro de la zona visible de `/map`, con todos los datos necesarios para representar sus puntos y sin consultar cada detalle.

Contrato funcional aprobado por Javier y visto bueno de Fernando para ampliar la fachada pública de P2, comunicados por Juanjo el 2026-11-15. Juanjo ha aprobado después el plan y autorizado expresamente la implementación, incluidos extensión, volumen y desempate. El ADR nuevo se conserva en `proposed` para revisión formal; no se atribuyen aprobaciones de PR inexistentes.

## Alcance

- Incluye: endpoint RF08 de lectura, rectángulo WGS84 obligatorio con extensión máxima, filtros básicos existentes, permisos del personal, respuesta ligera con truncado explícito y orden determinista.
- Fuera de alcance: pantalla, navegación, teselas, nuevas capas urbanas, distrito, departamento, agrupación de puntos, estadísticas, exportación y experimentos 2 y 3.
- Las capas urbanas mantienen sus contratos actuales; Javier implementa MSW, consulta cuando el mapa deja de moverse y muestra el aviso de truncado. No encadena peticiones automáticamente.
- Sin cambios de esquema, índices, PostGIS, cachés ni optimizaciones anticipadas. RF07 y su paginación permanecen intactos.

## Criterios de aceptación

1. Dado personal con `OPERATOR` o `ADMIN`, cuando consulta un rectángulo válido, entonces recibe 200 y solo incidencias dentro de sus cuatro bordes inclusivos; cada rol está autorizado expresamente. `TECHNICIAN` recibe 403 `FORBIDDEN` hasta que exista su ámbito por departamento (#192, #225; deuda D-S2).
   > **Nota (2026-12-12):** con [`incidents/011`](../../incidents/011-acceso-por-asignacion/spec.md) (#192), el `TECHNICIAN` entra en el mapa y solo ve su ámbito, que `findForMap` aplica antes de `limit` y `truncated`. Se cierra D-S2. Lo de aquí es la decisión original.
2. Dada una consulta válida sin token, cuando accede, entonces recibe 401 `UNAUTHENTICATED`; con token inválido/caducado recibe 401 `INVALID_TOKEN`, conforme al contrato común de identidad. Un usuario sin ninguno de los roles permitidos recibe 403 `FORBIDDEN`.
3. Dados límites ausentes, no finitos, fuera de rango, iguales o invertidos, cuando consulta, entonces recibe 422 `VALIDATION_ERROR`. Un parámetro que no puede convertirse a número recibe 400 `MALFORMED_REQUEST`.
4. Dado un rectángulo con amplitud superior a 0,5° en cualquiera de los ejes, cuando consulta, entonces recibe 422 `VALIDATION_ERROR` con el campo afectado y sin llamar a P2; amplitudes exactamente iguales a 0,5° se aceptan.
5. Dadas incidencias con distintos estados, categorías, prioridades y fechas, cuando combina los filtros, entonces se aplica AND entre filtros y OR entre estados; omitir `statuses` incluye todos los estados, sin colas iniciales por rol. Distrito y departamento no forman parte del contrato.
6. Dado un intervalo de fechas civiles, cuando filtra por creación, entonces incluye ambos días en `Europe/Madrid`, también en cambios de horario; un intervalo invertido recibe 422.
7. Dadas N coincidencias y un límite L, cuando consulta, entonces obtiene como máximo L puntos y `truncated = (N > L)`; con N=0, N<L y N=L es falso. Si omite `limit`, L=500; admite 1–1000 y fuera de ese rango recibe 422.
8. Dadas más coincidencias que el límite, cuando consulta, entonces conserva primero `URGENT`, `HIGH`, `MEDIUM`, `LOW`, sin prioridad al final; dentro de cada prioridad ordena por `createdAt` ascendente y luego `id` ascendente. Con datos iguales la selección es determinista.
9. Dada una respuesta, cuando el frontend representa los marcadores, entonces recibe exactamente los nueve campos del DTO acordado, además de `items` y `truncated` en el sobre; no recibe cursor, conteo, autor, descripción, fotos, distrito ni contexto urbano completo.
   > **Nota (2026-12-30):** con la spec [`incidents/020`](../../incidents/020-reportes-en-bandeja-y-mapa/spec.md) son diez: se añade `reportCount`, los reportes vigentes de la incidencia. Se cuentan con una sola consulta para todos los puntos devueltos.
10. Dada una incidencia sin coordenadas utilizables, cuando consulta, entonces no aparece como punto ni cuenta para truncar; no se inventa una posición. Una incidencia con coordenadas válidas aparece aunque su contexto urbano siga pendiente.
11. Dada la búsqueda en P2, cuando se ejecuta, entonces aplica área, validez de coordenadas y filtros antes de limitar, materializa como máximo `limit + 1` proyecciones y no ejecuta `COUNT` ni consultas de detalle por punto.
12. Dada la integración, cuando se verifica, entonces `search` solo utiliza la API pública de `incidents`; no accede a entidades/repositorios de P2 ni llama a `UrbanContextService` o `AssignmentService` para este endpoint.
13. Dado el contrato publicado, cuando se compara con esta spec, entonces OpenAPI refleja límites, errores y respuesta sin cursor; RF07 conserva su contrato y la excepción arquitectónica queda documentada y revisada.
14. Dadas dos incidencias en las que un `OPERATOR` confirmó la segunda como duplicado de la primera, cuando se consulta el mapa, entonces solo aparece la original; la confirmada como duplicado se descarta en la consulta de P2 antes del límite y de `truncated`. Un candidato `PENDING` o `REJECTED` no oculta nada. Es provisional hasta la unión de incidencias del DD-004. Desde la spec `search/016`, un candidato `MERGED` u `OBSOLETE` tampoco: la superviviente de una unión sigue en el mapa y la absorbida la quita `incidents`.

## Contrato (ADR-0008, excepción específica de RF08)

| Método | Ruta | Roles | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/search/map-incidents` | `OPERATOR`, `ADMIN` | Cuatro límites obligatorios; `statuses`, `categoryId`, `priority`, `createdFrom`, `createdTo`, `limit` opcionales | 200 `IncidentMapResponse` | 400, 401, 403, 422 |

### Área y extensión máxima

- `minLatitude`, `maxLatitude`, `minLongitude`, `maxLongitude`: números finitos en grados WGS84 (EPSG:4326); latitud en [-90, 90], longitud en [-180, 180].
- Todos obligatorios; `minLatitude < maxLatitude` y `minLongitude < maxLongitude`. No se admiten cajas degeneradas ni cruce del antimeridiano.
- Se incluyen los bordes. No se recorta silenciosamente al municipio ni se exige contexto territorial: un área sin coincidencias devuelve vacío.
- **Extensión inicial:** `maxLatitude - minLatitude <= 0.5` y `maxLongitude - minLongitude <= 0.5`, cada eje por separado. No basta con limitar el producto: permitiría franjas excesivamente largas.
- Cerca de Málaga son aproximadamente 56 km norte-sur y 45 km este-oeste: permite una vista urbana amplia y evita solicitar una provincia o país enteros. Es un límite funcional inicial revisable, no una capacidad medida, un área exacta en km² ni una comprobación de pertenencia a Málaga.
- Validación del servidor antes de consultar P2; el error indica `maxLatitude` o `maxLongitude`, según el eje, y el máximo de 0,5°. La comparación se realiza sobre los valores decimales recibidos, sin tolerancia que admita amplitudes superiores; el plan usa `BigDecimal` en la entrada para que un intervalo decimal exactamente igual al máximo no falle por resta binaria.
- Se reutiliza `shared.geo.GeoBoundingBox` para transportar los límites una vez validados; su validación por sí sola no impone esta extensión ni rechaza cajas degeneradas. No se modifican utilidades geo ni se añade Haversine: para seleccionar un rectángulo basta el predicado rectangular.
- OpenAPI describe la restricción entre parámetros y el 422; no se simula con un `maximum` individual en cada coordenada. Un test unitario y otro HTTP verifican el máximo exacto y su exceso en ambos ejes.

### Filtros

| Parámetro | Semántica |
|---|---|
| `statuses` repetible | Valores de `IncidentStatus`, combinados con OR. Omitido: todos. Conjunto explícito vacío: 422. |
| `categoryId` | ID positivo de categoría existente y activa, como RF07; incumplimiento: 422. |
| `priority` | Valor de `IncidentPriority`; omitido incluye cualquier prioridad, también nula. |
| `createdFrom`, `createdTo` | Fechas civiles `YYYY-MM-DD` inclusivas por creación en `Europe/Madrid`. Cada extremo es opcional. Se traducen a inicio incluido y comienzo del día posterior excluido. |

Filtros y rectángulo se combinan con AND. No se cambian los valores iniciales de RF07. Nombres, enums y semántica de fechas coinciden con la bandeja; se reutiliza `IncidentSearchCriteria` en P2 y las convenciones de validación existentes sin refactorizar RF07.

Distrito y departamento quedan expresamente excluidos: no se necesita contexto urbano para la lectura ni se arrastra la deuda de asignación/departamento.

### Volumen, truncado y orden

- Una sola petición, `limit` entero opcional: por defecto **500**, mínimo **1**, máximo **1000**.
- Son valores iniciales propuestos por el consumidor: 500 permite representar una zona densa sin hacer varias peticiones; 1000 fija un techo explícito para materialización, transferencia y marcadores. No proceden de un benchmark ni garantizan fluidez o latencia. Se revisarán con los experimentos de capacidad y las pruebas del frontend; cualquier cambio se coordinará y actualizará en spec/OpenAPI.
- No se declara un presupuesto de bytes: título y dirección siguen las restricciones existentes del dominio y varían de longitud.
- P2 hace una consulta limitada a `limit + 1`, como máximo 1001 proyecciones; sin `COUNT`, sin colección completa y sin consultas individuales de detalle. No se promete que PostgreSQL examine solo ese número de filas.
- Se devuelven los primeros `limit` puntos; la fila adicional solo determina `truncated`. Vacío: `{ "items": [], "truncated": false }`.
- Orden: prioridad `URGENT` → `HIGH` → `MEDIUM` → `LOW` → nula; después `createdAt ASC` (las más antiguas primero, como RF07) e `id ASC`.
- Con `truncated: true`, Javier muestra que hay más incidencias y pide acercar el mapa o aplicar filtros. No hay token, continuación ni encadenamiento automático.
- Se consulta cuando el mapa deja de moverse. El frontend no debe enviar una consulta durante cada movimiento. La coordinación de respuestas antiguas/cancelación pertenece a su pantalla, no a este backend.
- Los resultados son una lectura actual, no una instantánea persistente entre peticiones. Cambios concurrentes pueden modificar la selección.

### Excepción al cursor de ADR-0008

ADR-0008 establece cursor y `pageSize` máximo 100 para listados. **RF08 constituye una excepción deliberada y exclusiva:** consulta de una zona visible, `limit` 1–1000 y sobre `items/truncated`, sin `CursorPage`.

Paginar automáticamente una vista podría descargar miles de puntos y retener páginas de una zona que ya cambió. El mapa necesita una selección relevante y un aviso explícito de que debe reducir el área o filtrar, no recorrer un listado completo. El truncado no se oculta y el consumidor ha acordado no continuar automáticamente.

El plan formaliza la excepción con el [ADR-0016](../../../architecture/adrs/0016-permitir-respuesta-acotada-sin-cursor-para-el-mapa.md), en `proposed`, sin reescribir el contenido aceptado de ADR-0008 ni alterar otros listados. Según el proceso del repositorio, su aceptación requiere revisión de dos personas; los vistos buenos comunicados se registran como contexto, no se convierten automáticamente en aprobaciones de una PR aún inexistente. Juanjo ha autorizado expresamente implementar en esta rama; la aceptación formal del ADR queda para revisión del equipo antes de integrar.

La verificación incluye: contrato con `limit` y `truncated`; ausencia de parámetros/campos de cursor; N=L y N=L+1; consulta limitada sin `COUNT`; contrato RF07 intacto. OpenAPI verifica la forma del contrato, no sustituye la revisión humana del ADR.

### DTO y respuesta

Registros implementados:

```java
record IncidentMapPoint(
    Long id, String title, IncidentStatus status, Long categoryId,
    IncidentPriority priority, double latitude, double longitude,
    Instant createdAt, String normalizedAddress
) {}
record IncidentMapResponse(List<IncidentMapPoint> items, boolean truncated) {}
```

`priority` y `normalizedAddress` pueden ser nulos. Los demás campos son obligatorios; `createdAt` es un `Instant` ISO-8601 UTC. No se sintetiza ni geocodifica una dirección ausente; se entrega el valor almacenado.

```json
{
  "items": [
    {
      "id": 123,
      "title": "Farola fundida",
      "status": "VALIDATED",
      "categoryId": 4,
      "priority": "HIGH",
      "latitude": 36.7213,
      "longitude": -4.4214,
      "createdAt": "2026-11-10T09:30:00Z",
      "normalizedAddress": "Calle Larios, 5"
    }
  ],
  "truncated": false
}
```

No se incluyen datos de autor, descripción, fotos, historial, distrito ni contexto completo. El frontend puede abrir el detalle por ID bajo sus permisos existentes.

El esquema exige coordenadas no nulas; se excluyen defensivamente coordenadas no finitas o fuera de rango antes del límite. No se cambia la nulabilidad ni se debilita el esquema para probar casos imposibles. No se espera a los consumidores asíncronos de contexto/duplicados.

### Errores y seguridad

- JWT `Authorization: Bearer`; autorización en el servicio de `search` con `CurrentUserService.requireAnyRole(OPERATOR, ADMIN)`. `ADMIN` no hereda roles: se permite expresamente. `TECHNICIAN` queda fuera mientras no se pueda acotar a su departamento (D-S2).
  > **Nota (2026-12-12):** con [`incidents/011`](../../incidents/011-acceso-por-asignacion/spec.md) (#192), el `TECHNICIAN` entra en el mapa y solo ve su ámbito, que `findForMap` aplica antes de `limit` y `truncated`. Se cierra D-S2. Lo de aquí es la decisión original.
- ProblemDetail común, `application/problem+json`, `code`, `requestId`, `X-Request-ID`; validación con `errors[]`.
- 400 `MALFORMED_REQUEST`: números/entero, enums o fechas no interpretables.
- 401 `UNAUTHENTICATED` sin token o `INVALID_TOKEN` con token inválido/caducado; 403 `FORBIDDEN`.
- 422 `VALIDATION_ERROR`: límite geográfico ausente, rango/orden/extensión inválidos, `limit` fuera de 1–1000, categoría inválida, estados vacíos o intervalo de fechas invertido.
- 500 `INTERNAL_ERROR`: fallo inesperado, sin detalles internos. Un fallo SQL no se transforma en vacío.
- No se crea un manejador HTTP alternativo ni un código de cursor para un recurso sin cursor.

### OpenAPI

Se documentarán límites obligatorios, amplitud máxima entre pares, enums, fechas, valor inicial y máximo de `limit`, campos nulos, `createdAt`, truncado, ausencia de cursor y errores.

La instantánea `docs/api/openapi.json` se generará con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`, nunca a mano; segunda generación sin diferencias y verificación sin modo actualización. RF07 debe conservar su contrato. Javier adapta MSW al acuerdo y después genera tipos desde OpenAPI; sus archivos no se modifican en esta entrega.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno. Lectura que no dispara enriquecimiento, importaciones ni notificaciones.

## Datos (ADR-0005)

Sin tablas, columnas, migraciones ni copias persistidas de incidencias en `search`. Coordenadas, dirección, prioridad y creación siguen siendo de P2. Se usa una proyección de los nueve campos en la consulta, no la entidad completa ni una lectura de detalles por punto.

No se añaden índices, PostGIS o caché. El límite de área y filas no garantiza un plan SQL barato; se medirá después con el kit y las métricas comunes.

## Impacto en otros módulos

- **`search` / Javier:** Juanjo implementa el backend RF08 según el reparto de Fase 2; Javier ha validado el consumo y revisará el cambio. Conserva pantalla, MSW, eventos del mapa y aviso.
- **P2 `incidents` / Fernando:** visto bueno para ampliar la fachada raíz con consulta geográfica limitada y DTO mínimo. El plan declara por separado servicio/API pública y consulta interna de su repositorio. `search` no accede a entidades, repositorios ni subpaquetes internos. Fernando revisa todos los cambios de P2; no se modifica la consulta RF07 ni la de duplicados.
- **`identity` y `shared`:** reutilización de roles, catálogo y errores. Se reutiliza `GeoBoundingBox` sin modificar `shared.geo`; no hay nuevos cálculos de distancias.
- **`urbancontext` y `lifecycle`:** sin cambios ni nuevas llamadas/dependencias para RF08.
- **Arquitectura:** excepción de respuesta/cursor que se registra en un ADR y su índice, sin nueva relación entre módulos ni cambio de C4.
- **Experimentos 2 y 3:** solo dependencias registradas: kit k6, métricas y SLO de Fernando; dataset/restauración de José; aplicación terminada y tag congelado. No se preparan escenarios ni scripts.

## Tests necesarios

La matriz criterio → test y los comandos están en el plan. Implementación verificada el 2026-11-15: 83 pruebas nuevas en siete clases; ejecución específica con regresiones, contrato y modularidad de 102 pruebas en verde; suite completa de 1521 pruebas, sin fallos, errores ni omitidas. OpenAPI regenerado dos veces con resultado idéntico; rutas y esquemas anteriores intactos. Revisión humana y aceptación formal del ADR pendientes.

- Unitarios: validación de área y extensión decimal exacta, límite, filtros/fechas, autorización antes de llamar a P2, mapeo de DTO, truncado y delegación única.
- Web: binding/422/400, serialización, nulos, `createdAt`, sobre sin cursor y ProblemDetail/cabeceras.
- PostgreSQL 16/Testcontainers: rectángulo/bordes, filtros antes del límite, prioridad/fecha/ID, coordenadas inválidas representables, N=0/L-1/L/L+1, techo 1001, proyección y SQL sin `COUNT`.
- HTTP con JWT real: tres roles permitidos, ciudadano 403, token ausente/inválido/caducado 401; contexto aún no calculado no bloquea.
- `OpenApiContractTest`, `ModularityTests`, regresión RF07 y suite completa `./mvnw -B verify`. No se afirmará capacidad sin mediciones.

## Supuestos y decisiones

- `[CONFIRMADO]` Contrato `limit/truncated`, ruta, roles, nombres de filtros, exclusión de distrito/departamento, nueve campos y consulta `limit + 1` sin `COUNT`: respuesta de Javier comunicada por Juanjo.
- `[CONFIRMADO]` Fernando permite ampliar la API pública de P2 con revisión, sin acceso cruzado a internals y sin esquema/índices nuevos.
- `[INFERIDO]` Fecha ascendente e ID ascendente, con prioridad nula al final, concretan el orden solicitado y mantienen el criterio de relevancia de RF07.
- `[INFERIDO]` 500 por defecto y 1000 de máximo adoptan la referencia del consumidor como límites iniciales revisables, no como resultado de rendimiento.
- `[INFERIDO]` 0,5° por eje es una primera restricción urbana simple y verificable; entrada decimal exacta evita aceptar/rechazar el borde por redondeo.
- `[CONFIRMADO]` Spec y plan aprobados por Juanjo. Tras revisar el hito de implementación, autoriza crear commits, publicar la rama, abrir PR y resolver correcciones técnicas dentro del alcance. No autoriza merge ni sustituye las revisiones humanas de Javier/Fernando o la aceptación formal del ADR.

## Preguntas abiertas

No quedan decisiones funcionales abiertas. Juanjo ha aprobado las concreciones `[INFERIDO]` con el plan; no se atribuye esa aprobación a los compañeros. ADR-0016 aceptado el 2026-12-02 tras las revisiones explícitas de Javier/José; Fernando aprobó la fachada P2 y la entrega restringida. Las evidencias están enlazadas en el ADR. Las menciones anteriores a revisiones pendientes describen el estado inicial de implementación; la integración de la PR sigue siendo una acción humana independiente.
