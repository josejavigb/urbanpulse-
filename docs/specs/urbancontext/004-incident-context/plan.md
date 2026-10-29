# Plan · 004 · Contexto por incidencia

1. [x] Entidades, DTO y migración propia, con unicidad por incidente/fuente.
2. [x] Resolver puro: pruebas de calidad, territorios ambiguos y distancia de candidatos.
3. [x] Servicio transaccional, asociación explícita y listener asíncrono.
   Integración Testcontainers: evento repetido, selección inválida, 201 y rollback.
4. [x] Suite completa: 468 pruebas, 0 fallos, 0 errores; BUILD SUCCESS.
   Diff revisado, commits pequeños y PR encadenada sobre #75.

Pruebas: `./mvnw -Dtest=ContextResolverTest,UrbanContextIntegrationTest,ModularityTests test`
y `./mvnw -B verify`. Java 17 y configuración temporal del entorno, como spec 001.
No hay endpoint ni cambio OpenAPI. Las rutas HTTP futuras se definirán una vez
que esté integrada la fachada de roles de P1.

## Compatibilidad con JWT de P1

Se simula exclusivamente la fachada pública CurrentUserService en los tests que
crean incidencias. @MockitoBean y currentUserId=1 en los contextos de test de
Spring; en el reinicio de 006 se añade una TestConfiguration con bean @Primary
a ambos ApplicationContext. No se depende de DevCurrentUserService, no se desactiva
autenticación ni se simulan servicios de incidencias, eventos o repositorios.

Regresión reproducida combinando las tres clases antiguas con P1 #66: 7 pruebas,
1 fallo (201 esperado, 401 recibido) y 4 errores UnauthenticatedException.
Verificación focalizada en esta rama después del cambio: 4 pruebas, 0 fallos,
0 errores, 0 omitidas; BUILD SUCCESS. La integración #90 ya contenía estos mocks;
se llevan a las PR anteriores para no esperar a esa entrega.
