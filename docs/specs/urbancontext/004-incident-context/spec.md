---
estado: implementada
modulo: urbancontext
rf: [RF21, RF22, RF23, RF24, RF26]
autor: juanjosolerg
fecha: 2026-10-27
---

# 004 · Fotografía del contexto urbano de la incidencia

Issue #74. Depende de #72 / PR #75. El usuario delega implementación y revisión
final, autorizando PR encadenadas sin merges.

## Objetivo

Enriquecer una incidencia con territorio y candidatos a activos usando únicamente
catálogos locales de P5. Si no hay datos, guardar calidad no disponible sin
bloquear el alta. La fotografía queda reproducible, incluso si cambia el catálogo.

## Criterios de aceptación

1. Tras confirmar `IncidentCreated`, un listener asíncrono propio guarda el
   contexto sin llamar a ninguna fuente externa. Un rollback no enriquece.
2. Repetir un evento no modifica la fotografía ni duplica observaciones; la
   unicidad se garantiza también en PostgreSQL con ON CONFLICT.
3. Se calculan los territorios con punto-en-polígono; se conservan coincidencias
   múltiples de límites compartidos, sin asignar arbitrariamente una sola.
4. Los candidatos pasan prefiltro y Haversine, se ordenan por distancia en metros
   con desempate estable. Radio configurable (100 m por defecto, máximo 5 km)
   y máximo 20 candidatos por fotografía, para mantener acotada la vista.
5. No se elige un activo automáticamente. Una selección explícita de la API Java
   solo admite candidatos de la fotografía. La versión optimista evita perder
   selecciones concurrentes. La distancia es evidencia de proximidad, no una
   confianza probabilística ni identificación cierta del activo.
6. Sin fuente válida: UNAVAILABLE. Fuente caducada o último intento fallido con
   copia anterior: DEGRADED. Todas válidas: AVAILABLE. La calidad corresponde a
   enrichedAt, no se reescribe al consultar después.
7. Cada observación conserva source, sourceUrl, ingestedAt, expiresAt, calidad y
   code. observedAt es null cuando el Ayuntamiento no da una fecha verificable.
8. Fuente caída no impide el 201 del POST de P2; no se cambian archivos de P2.

## Contrato

API Java pública `UrbanContextService.enrich`, `findByIncidentId` y `selectAsset`.
DTO inmutable `UrbanContextResponse` con localización, fechas, calidad,
coincidencias territoriales, candidatos, fuentes y selección explícita.
`URBAN_CONTEXT_NOT_FOUND` (404) si el evento aún no se ha procesado;
`INVALID_URBAN_ASSET` (422) si la selección no es un candidato.

No se exponen endpoints todavía: el usuario exige esperar la integración de P1
#66 para comprobar roles sin modificar ese bloque ni crear autenticación paralela.
RF24 queda preparado como API Java y contrato de vista, no completado por HTTP.

## Eventos y datos

Consume solo `incidents.IncidentCreated`, con `@ApplicationModuleListener`.
Activa `@EnableAsync` desde configuración propia. Migración nueva
`V202610271610__urbancontext_create_contexts.sql` para `urban_contexts` y
`external_observations`. La FK une únicamente tablas propias; no apunta a Incident.

## Supuestos y límites

- [CONFIRMADO] Snapshot propio y consistencia eventual, según ADR-0003/0004.
- [CONFIRMADO] No se modifica otro módulo ni se añade framework de seguridad.
- [CONFIRMADO] Integración HTTP bloqueada a petición del usuario hasta P1 #66.
- [INFERIDO] 100 m es un radio inicial de proximidad, configurable; no es una
  decisión de negocio que seleccione automáticamente un activo.
- [PENDIENTE EXTERNO] Verificación real de fuentes, autorizada como pendiente.

Las deudas y límites operativos se documentan en `../deuda-tecnica.md`.
