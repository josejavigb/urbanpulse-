# Plan · 003 · Catálogos municipales

1. [x] Entidades y migración propia: UrbanArea, UrbanAsset, UrbanSourceState y
   repositorios internos. Testcontainers valida Hibernate/Flyway.
2. [x] Parser GeoJSON y cliente municipal limitado. Tests de ejes, CRS y propiedades.
3. [x] Writer transaccional e importación programada desactivada por defecto.
   Tests de idempotencia y mantenimiento de datos ante fallo.
4. [x] Interfaz nombrada `shared.geo` para respetar fronteras Modulith.
5. [x] Suite completa: 460 pruebas, 0 fallos, 0 errores; BUILD SUCCESS.
   Diff revisado y PR encadenada sobre #73.

Comandos: `./mvnw -Dtest=GeoJsonCatalogParserTest,UrbanCatalogIntegrationTest,ModularityTests test`
y `./mvnw -B verify`. Se emplea JDK 17 temporal y ajustes de proxy fuera del
repositorio, igual que en la spec 001. No se omiten errores ni tests.

No hay endpoints, por lo que no cambia OpenAPI. C4 ya representa el módulo y
sus fuentes; no se introducen contenedores ni decisiones arquitectónicas nuevas.
