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
