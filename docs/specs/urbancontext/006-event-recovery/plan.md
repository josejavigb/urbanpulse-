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

## Compatibilidad con JWT de P1

Se simula exclusivamente la fachada pública CurrentUserService en los tests que
crean incidencias. @MockitoBean y currentUserId=1 en los contextos de test de
Spring; en el reinicio de 006 se añade una TestConfiguration con bean @Primary
a ambos ApplicationContext. No se depende de DevCurrentUserService, no se desactiva
autenticación ni se simulan servicios de incidencias, eventos o repositorios.

Regresión reproducida combinando las tres clases antiguas con P1 #66: 7 pruebas,
1 fallo (201 esperado, 401 recibido) y 4 errores UnauthenticatedException.
Verificación focalizada en esta rama después del cambio: 7 pruebas, 0 fallos,
0 errores, 0 omitidas; BUILD SUCCESS. La integración #90 ya contenía estos mocks;
se llevan a las PR anteriores para no esperar a esa entrega.
