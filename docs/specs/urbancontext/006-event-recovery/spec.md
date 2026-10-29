---
estado: implementada
modulo: urbancontext
rf: [RF26]
autor: juanjosolerg
fecha: 2026-10-27
---

# 006 · Recuperar publicaciones tras reinicios

Issue #80. Rama `fix/urban-context-event-recovery`, encadenada sobre #79.
El usuario delega la revisión final y ha autorizado expresamente añadir el registro
JDBC de ADR-0004 al pom.xml compartido. No se modifica código de P1–P4.

## Problema y solución

D-UC1: el consumidor P5 podía perder un evento al caer tras confirmar la incidencia.
Usar el registro JDBC ya previsto por ADR-0004, sin broker ni tecnología alternativa.
Se conserva `@ApplicationModuleListener`, el evento de P2 y la idempotencia propia.

## Criterios de aceptación

1. Dado un consumidor que falla, tras el alta existe una publicación durable
   pendiente y no se marca completada. Prueba de regresión primero en rojo.
2. Dada una transacción de alta revertida, no quedan publicación ni contexto.
3. Dada una publicación pendiente, cerrar la primera aplicación y arrancar otra
   contra el mismo PostgreSQL recupera el contexto y marca la entrega completada.
4. Repetir el enriquecimiento recuperado conserva la fotografía y sus tres
   observaciones; no hay duplicados.
5. Flyway aplica el esquema V2 exacto de Modulith 2.0.9 y su inicializador DDL
   automático permanece desactivado. Se usa la versión gestionada por el BOM.
6. Suite completa y fronteras de módulos en verde; el alta no hace llamadas
   externas. El registro participa en la transacción del alta.

## Archivos e impacto compartido

- `pom.xml`: añadir exclusivamente spring-modulith-starter-jdbc.
- Migración nueva `V202610271630__urbancontext_event_publication_registry.sql`:
  tabla compartida `event_publication`, columnas V2 e índices del proveedor.
- `application.yml`: desactivar DDL paralelo y activar recuperación al arrancar
  para todos los módulos, con referencia a ADR-0004. Sin PropertySource de P5.
- CI general al dirigirse a develop; se retira el workflow backend duplicado.
- Según revisión de P2: cerrar únicamente su fila D-07 y aclarar en AGENTS.md
  la entrega al menos una vez y la idempotencia de todos los consumidores.
- Tests nuevos P5, documentación y entrada propia en CHANGELOG.md.

La infraestructura afecta a los listeners transaccionales de todo el backend;
por eso su activación fue autorizada por el usuario y debe revisarla el equipo.
No se modifica el estado proposed del ADR. Sin endpoints, DTO HTTP ni cambios C4:
se implanta infraestructura ya representada en los ADR.

## Operación

Tras un fallo, la publicación permanece en PostgreSQL. El siguiente arranque
reanuda las incompletas. Si vuelve a fallar, sigue pendiente para otro arranque;
no se promete un planificador de reintentos periódicos. La entrega es al menos
una vez: el consumidor idempotente evita duplicar el contexto.
Las publicaciones completadas se conservan; su retención se acordará con el equipo
si el volumen deja de ser el de una práctica local. No se purgan automáticamente.
La persistencia requiere conservar el volumen PostgreSQL entre arranques.

## Evidencia inicial

Sin registro, `create_failedConsumer_keepsDurablePublication` falla con
«El evento debe sobrevivir a una caída del consumidor: Expecting actual not to be null».
Tras añadir el registro, esa prueba pasa. Los cinco tests focalizados pasan
(incluidas fronteras), y la suite completa confirma 471 pruebas, 0 fallos,
0 errores y BUILD SUCCESS con Java 17 y PostgreSQL 16. El test de reinicio
cierra realmente el primer ApplicationContext y crea uno nuevo con la misma base.
