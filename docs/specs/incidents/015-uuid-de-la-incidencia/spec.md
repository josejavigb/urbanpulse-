---
estado: implementada       # borrador | aprobada | implementada
modulo: incidents
rf: [RF03, RF18]
autor: Fernando Pinilla Molina
fecha: 2026-12-04
---

# 015 · UUID estable de la incidencia

[#196](https://github.com/josejavigb/urbanpulse-/issues/196) · R2. Aplica la alternativa A del [DD-001 §6.2](../../../design-docs/DD-001-arquitectura-segunda-iteracion.md) y prepara el [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) (#197).

## Objetivo

En la segunda iteración, la auditoría y los datos externos salen del monolito y necesitan identificar una incidencia sin depender de su `Long` local. El DD-001 elige añadir una columna `uuid` única y estable, y mantener el `Long` como clave interna y en las URL.

Esta spec:
- da un UUID a cada incidencia, nueva o anterior a la migración;
- lo expone en la API y en el evento de alta;
- ofrece a los demás módulos cómo pasar de un identificador al otro.

## Alcance

- **Incluye:**
  - la columna `uuid` con su migración, rellenada para las filas existentes;
  - la generación del UUID en el alta;
  - el campo `uuid` en las respuestas de incidencia;
  - `incidentUuid` en `IncidentCreated`;
  - métodos de la fachada para traducir entre los dos identificadores;
  - la compatibilidad con la carga SQL y con los eventos ya guardados;
  - el ADR-0018 (en esta misma PR);
  - la actualización de los tipos y fixtures del frontend, sin cambio de comportamiento;
  - el CHANGELOG y la deuda.
- **Fuera de alcance:**
  - rutas con UUID (`/incidents/{uuid}`): el DD-001 las descarta en esta iteración (alternativa C);
  - el sobre común de eventos entre servicios y su envío (DD-001 §7.2, ADR de comunicación);
  - cambiar `shared.AuditableAction`, que es de P1, o los eventos de P3;
  - la unión y separación de incidencias (DD-004, #197);
  - el consumo del UUID en los servicios de auditoría y de datos externos (José y Juanjo).

## Contrato (ADR-0008)

Solo se añaden campos; nada se retira ni cambia de tipo.

| Método y ruta | Cambio |
|---|---|
| `POST /api/v1/incidents` (201) | `IncidentResponse` gana `uuid` (string, formato `uuid`) |
| `GET /api/v1/incidents/{id}` | Igual |
| `GET /api/v1/incidents?reporter=me` | `IncidentSummary` gana `uuid` (decisión 2) |

`docs/api/openapi.json` se regenera.

## Diseño

- **Columna.** `incidents.uuid uuid not null default gen_random_uuid()`, con una restricción `unique`.
  - Al añadirla con un valor por defecto volátil, PostgreSQL da un UUID distinto a cada fila existente.
  - El valor por defecto se queda para que la carga SQL (`scripts/volume-data/sql/20-incidents.sql`), que no conoce la columna, siga funcionando.
- **Entidad.** `Incident` asigna `UUID.randomUUID()` al crearse. Se mapea `nullable = false, updatable = false`, de modo que el valor no cambia nunca después del alta.
- **Fachada (`IncidentService`).**
  - `uuidOf(Long incidentId)`: el UUID de una incidencia, o `IncidentNotFoundException` si no existe;
  - `idOf(UUID incidentUuid)`: el camino inverso.

  No exigen rol ni leen el usuario actual, para que sirvan desde un listener, igual que `UserDirectory`.
- **Evento.** `IncidentCreated` añade `UUID incidentUuid` al final. Los consumidores actuales (P4 y P5) no lo necesitan todavía. Una publicación guardada antes del cambio se deserializa con `incidentUuid` nulo, y los consumidores siguen funcionando.

## Criterios de aceptación

1. **Incidencias existentes.**
   - **Dada** una base con incidencias anteriores a la migración, **cuando** se aplica, **entonces** todas tienen un UUID no nulo y distinto.
   - Al reiniciar la aplicación los UUID no cambian.
   - Lo comprueba un test de integración con Testcontainers que inserta filas con el esquema anterior.
2. **Alta.** **Cuando** se crea una incidencia, **entonces** tiene un UUID nuevo, el 201 lo devuelve en `uuid` y el detalle devuelve el mismo.
3. **Unicidad.** **Dado** un UUID ya usado, **cuando** se intenta guardar otra incidencia con él, **entonces** la base de datos lo rechaza.
4. **Inmutable.** **Dada** una incidencia, **cuando** cambia de estado, prioridad o asignación, **entonces** su UUID sigue siendo el mismo.
5. **Fachada.**
   - `uuidOf` e `idOf` son inversos entre sí.
   - Con un identificador que no existe, lanzan `IncidentNotFoundException`.
   - Funcionan sin usuario en sesión.
6. **Evento.** `IncidentCreated` lleva el mismo `incidentUuid` que la fila guardada.
7. **Evento antiguo.** Una publicación de `IncidentCreated` guardada sin `incidentUuid` se reenvía y se procesa sin errores en los listeners de P4 y P5.
8. **Compatibilidad.**
   - Las rutas numéricas, los cursores y los enlaces actuales no cambian.
   - `OpenApiContractTest` solo muestra campos añadidos.
   - `VolumeDataIntegrationTest` y `volume.mjs generate`/`verify` siguen pasando.
   - `./mvnw -B verify` y los tests del frontend están en verde (`npm ci`, `npm run lint`, `npm run build` y `npm test`).
9. **Frontend.** Tras regenerar los tipos, `uuid` es obligatorio en `Incident` e `IncidentSummary`, y los fixtures tipados lo incluyen. El frontend no muestra el uuid ni cambia de comportamiento.

## Eventos (ADR-0004)

- **Publica:** `IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt, UUID incidentUuid)`.
- **Consume:** nada.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__incidents_add_uuid.sql`, con la columna, su valor por defecto y la restricción `unique`. No se edita ninguna migración integrada.

## Impacto en otros módulos

- **P4 y P5 (cambios en tests de otros bloques):** el registro `IncidentCreated` gana un componente, así que hay que actualizar las construcciones `new IncidentCreated(` en sus tests (9 ficheros, 17 construcciones). No cambia la lógica de producción de esos módulos. Se pide revisión a sus dueños.
  - `search` (P4), 2 ficheros: `DuplicateDetectionServiceTest` (6), `IncidentCreatedDuplicateListenerTest` (1).
  - `urbancontext` (P5), 7 ficheros: `ContextResolverTest` (1), `UrbanContextAuthenticatedHttpTest` (1), `UrbanContextConcurrencyTest` (2), `UrbanContextHttpIntegrationTest` (1), `UrbanContextIntegrationTest` (2), `UrbanContextOperatorConcurrencyTest` (2), `UrbanContextRestartIntegrationTest` (1).
  - Revisión: Juanjo (@juanjosolerg) para `urbancontext` y Javi (@Javier-Hernando) para `search`, según `docs/reparto.md`.
- **P3 y P4 (constructores de `IncidentResponse` en tests):** el DTO gana `uuid`, así que hay que añadirlo en un constructor de cada uno de 7 tests de `lifecycle` (revisa José, @josejavigb) y en `DuplicateDetectionServiceTest` de `search`. Tampoco cambia la lógica de producción. El detalle, en el plan.
- **P1 y P3:** pueden usar `uuidOf` cuando el sobre de eventos lo necesite; no cambia nada suyo.
- **Frontend:** no muestra el uuid ni cambia de comportamiento. Los tipos se regeneran desde el contrato (`npm run generate:api`, que también se ejecuta antes de `dev`, `build` y `test`; `api.d.ts` no se sube). Como `Incident` (`features/incidents/detail/detailApi.ts`) e `IncidentSummary` (`features/incidents/list/myIncidentsApi.ts`) son `Required<...>` del esquema, `uuid` pasa a ser obligatorio y se añade a los fixtures tipados como `IncidentSummary`: `IncidentCard.test.tsx` y `MyIncidentsPage.test.tsx`. El fixture de `detail/testFixtures.ts` no está tipado y no lo exige. `InboxIncident` (bandeja, P4) no cambia.
- **Comunicación:** al aprobar la spec, se avisa a José y a Juanjo del contrato.

## Supuestos

- `[CONFIRMADO]` DD-001 §6.2 elige la alternativa A: columna `uuid` nueva, con el `Long` como clave y en las URL. El DD-001 está integrado (PR #189) y validado por el profesor el 1/12.
- `[CONFIRMADO]` DD-001 §7.2: los eventos internos pueden seguir llevando el `Long`, y añaden el UUID solo los que lo necesiten para salir. El detalle lo decide esta spec.
- `[CONFIRMADO]` `gen_random_uuid()` existe en PostgreSQL 16 sin extensiones.
- `[CONFIRMADO]` La tabla de decisiones del DD-004 (§8) dice que el UUID adicional "requiere ADR, coordinado con DD-001". Se cubre con el ADR-0018 de esta PR (decisión 1).

## Decisiones

Respuestas de Fernando, 2026-12-04.

1. **ADR:** se escribe en esta misma PR, con la skill `adr`, el ADR-0018 "UUID estable de la incidencia junto al id numérico", porque el DD-004 lo exige y así no se bloquea la spec. Se pide la revisión de Nacho (@IgnacioUMA) como coordinador del DD-001.
2. **Dónde aparece el `uuid`:** en `IncidentResponse` (alta y detalle) y en `IncidentSummary` (Mis incidencias), que son de P2. Los DTO de la bandeja y del mapa son de P4: lo deciden en su spec.
3. **Eventos:** solo `IncidentCreated` lleva `incidentUuid`, porque es el único que sale hacia el servicio de datos externos.
4. **Issue:** la PR usa `Closes #196`. El consumo en los otros servicios va en las issues de José y Juanjo.
