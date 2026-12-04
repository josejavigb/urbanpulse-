---
estado: borrador        # borrador | aprobada | implementada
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
| `GET /api/v1/incidents?reporter=me` | `IncidentSummary` gana `uuid` (pregunta abierta 2) |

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
   - `./mvnw -B verify` y los tests del frontend están en verde. El frontend acepta el campo nuevo sin cambios.

## Eventos (ADR-0004)

- **Publica:** `IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt, UUID incidentUuid)`.
- **Consume:** nada.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__incidents_add_uuid.sql`, con la columna, su valor por defecto y la restricción `unique`. No se edita ninguna migración integrada.

## Impacto en otros módulos

- **P4 y P5:** el registro `IncidentCreated` gana un componente. Si construyen el evento a mano en sus tests, hay que añadirlo. Se declara en el plan y se les pide revisión.
- **P1 y P3:** pueden usar `uuidOf` cuando el sobre de eventos lo necesite; no cambia nada suyo.
- **Frontend:** nada obligatorio. Los tipos se regeneran desde el contrato.
- **Comunicación:** al aprobar la spec, se avisa a José y a Juanjo del contrato.

## Supuestos

- `[CONFIRMADO]` DD-001 §6.2 elige la alternativa A: columna `uuid` nueva, con el `Long` como clave y en las URL. El DD-001 está integrado (PR #189) y validado por el profesor el 1/12.
- `[CONFIRMADO]` DD-001 §7.2: los eventos internos pueden seguir llevando el `Long`, y añaden el UUID solo los que lo necesiten para salir. El detalle lo decide esta spec.
- `[CONFIRMADO]` `gen_random_uuid()` existe en PostgreSQL 16 sin extensiones.
- `[PENDIENTE]` La tabla de decisiones del DD-004 (§8) dice que el UUID adicional "requiere ADR, coordinado con DD-001". Ver la pregunta abierta 1.

## Preguntas abiertas

1. **ADR del identificador.**
   - **A (recomendada):** escribir en esta misma PR, con la skill `adr`, un ADR corto "UUID estable de la incidencia junto al id numérico". Se pide la revisión de Nacho como coordinador del DD-001.
   - **B:** esperar a que Nacho lo incluya en el ADR de comunicación del DD-001. Esta spec queda bloqueada hasta entonces.
2. **Dónde aparece el `uuid` en la API.**
   - **A (recomendada):** en `IncidentResponse` (alta y detalle) y en `IncidentSummary` (Mis incidencias), que son de P2.
   - **B:** solo en `IncidentResponse`.

   Los DTO de la bandeja y del mapa son de P4: si los quieren, lo deciden en su spec.
3. **Qué eventos de P2 llevan el UUID.**
   - **A (recomendada):** solo `IncidentCreated`, porque es el único que sale hacia el servicio de datos externos (contexto).
   - **B:** también `CommentAdded`.
4. **Enlace con la issue.**
   - **A (recomendada):** `Closes #196` si los criterios se cumplen. El consumo en los otros servicios va en las issues de José y Juanjo.
   - **B:** `Refs #196`.
