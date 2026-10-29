# Plan · 006 · Recuperación de eventos

## Revisión del 29 de octubre de 2026

- [x] Actualizar con develop 7338e41, conservando todos sus cambios y las entradas del changelog.
- [x] Mover las dos propiedades compartidas a application.yml y eliminar PropertySource/fichero P5.
- [x] Retirar el workflow backend duplicado; usar el CI general de la PR contra develop.
- [x] Documentar idempotencia en AGENTS y cerrar únicamente D-07, según petición del responsable P2.
- [x] Verificar 9 pruebas focalizadas y suite completa: 875 pruebas, 0 fallos,
  0 errores, 0 omitidas; BUILD SUCCESS con Java 17 y PostgreSQL 16.

La rama incluye #83, fusionada por el equipo antes de esta revisión. No se
modifica código de P1–P4 ni el contrato HTTP generado.

## Evidencia histórica

- [x] Reproducir D-UC1 con test @Tag("regression") y fallo del consumidor.
- [x] Inspeccionar fuentes oficiales del artefacto Modulith 2.0.9 para esquema V2
  y propiedad de recuperación; añadir dependencia y migración Flyway nueva.
- [x] La prueba de publicación durable pasa con el cambio mínimo.
- [x] Rollback, reinicio de contextos separados y mismo PostgreSQL, idempotencia
  y ModularityTests: `./mvnw -Dtest=UrbanContextEventRecoveryTest,UrbanContextRestartIntegrationTest,ModularityTests test`.
- [x] `./mvnw -B verify`: 471 pruebas, 0 fallos, 0 errores; BUILD SUCCESS.
  Diff revisado y D-UC1 actualizada.
- [x] Retirar el workflow backend P5 según revisión; la PR ahora apunta a develop
  y usa el CI general, sin ejecuciones duplicadas.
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
