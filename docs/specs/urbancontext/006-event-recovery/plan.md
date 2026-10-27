# Plan · 006 · Recuperación de eventos

- [x] Reproducir D-UC1 con test @Tag("regression") y fallo del consumidor.
- [x] Inspeccionar fuentes oficiales del artefacto Modulith 2.0.9 para esquema V2
  y propiedad de recuperación; añadir dependencia y migración Flyway nueva.
- [x] La prueba de publicación durable pasa con el cambio mínimo.
- [x] Rollback, reinicio de contextos separados y mismo PostgreSQL, idempotencia
  y ModularityTests: `./mvnw -Dtest=UrbanContextEventRecoveryTest,UrbanContextRestartIntegrationTest,ModularityTests test`.
- [x] `./mvnw -B verify`: 471 pruebas, 0 fallos, 0 errores; BUILD SUCCESS.
  Diff revisado y D-UC1 actualizada.
- [x] Workflow nuevo P5 backend para verificar la suite completa en PR encadenadas,
  sin cambiar el CI existente.
- [x] Commits pequeños y push; PR #82 encadenada sobre #79, sin merge. Declarada infraestructura
  compartida autorizada y necesidades de revisión del equipo.
