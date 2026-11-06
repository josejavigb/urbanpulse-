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

## Corrección con formatos municipales confirmados · #169 · 2026-11-06

Bug comunicado por el equipo: campos de barrios/distritos distintos, JSON EMT de líneas/paradas y raíz FNMT ausente de algunos JDK. Regresiones primero, sin nuevos RF ni cambios de otros bloques; petición expresa del usuario autoriza el SSL bundle acotado en application.yml y los certificados públicos en recursos.

1. [x] Reproducir errores con `MunicipalFormatRegressionTest`: EMT no aceptado y defaults territoriales erróneos. Introducir lector de líneas/paradas, primera aparición por codParada, coordenadas validadas y defaults reales conservando overrides. Fixtures GeoJSON territoriales actualizadas a ID_DISMUNI sin retirar aserciones.
2. [x] Reproducir SSLHandshakeException con HTTPS local en `MunicipalTlsRegressionTest`; aplicar SSL bundle municipal a la conexión individual. Verificar certificado ajeno/nombre incorrecto rechazados, no redirecciones, tamaño máximo y confianza global intacta. Certificado y clave ficticios solo para tests; raíces públicas FNMT en main/resources con huellas y procedencia.
3. [x] `MunicipalSslBundleTest` carga application.yml real y verifica las dos raíces, vigencia, firma propia, huellas y ausencia de clave privada. `UrbanCatalogIntegrationTest` verifica EMT deduplicado y conservación de copia/ingesta ante coordenadas inválidas. Fuentes, D-UC3 y changelog actualizados; no se certifican descargas externas no ejecutadas.
4. [x] Suite completa sobre base daaf68b: 1433 tests, 0 fallos, 0 errores, 0 omitidos, BUILD SUCCESS; incluye contrato y fronteras. Frontend: 382 tests, lint y build correctos. JAR inspeccionado: dos raíces públicas FNMT y ninguna identidad/claves de test. Publicación por PR propia para revisión, sin merge.

Evidencia inicial: prueba de formatos falló con un error y un fallo antes del arreglo; prueba TLS falló con SSLHandshakeException antes de aplicar el bundle. Focalizadas posteriores: 27 tests correctos; configuración/integración ampliada 5 correctos y tests finales de formatos/TLS/bundle 5 correctos. No se suman como pruebas distintas: son ejecuciones solapadas.

Actualización final de base: rebase sobre dfa24ad con #164/#166 integradas, sin cambios en backend, pom.xml ni OpenAPI respecto a daaf68b (diff verificado). Por eso el resultado backend de 1433 pruebas corresponde a código idéntico. Frontend repetido sobre la base final: 385 tests, 41 ficheros, lint y build correctos. La inspección del Dockerfile y .dockerignore de #155 confirma que copia estos recursos al empaquetar el JAR; no se ha modificado ni integrado esa rama ni afirmado una descarga municipal real desde el contenedor.
