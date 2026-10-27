# Plan · 007 · Validación de catálogos

1. [x] Regresiones en rojo en MunicipalGeoJsonValidationTest para campos inválidos
   y elementos no Feature; comprobar MultiPolygon, huecos y duplicados.
2. [x] Validar tipos sin coerción y estructura de cada Feature, sin refactors ajenos.
3. [x] Testcontainers: fallo de guardado después de borrar la copia previa, con
   rollback que conserva filas e ingesta.
4. [x] 21 pruebas focalizadas y `./mvnw -B verify`: 483 pruebas, 0 fallos,
   0 errores; BUILD SUCCESS. Diff y documentación revisados.
5. [x] Commits pequeños y push; PR #83 encadenada sobre #82, sin merge.

Comando focalizado: `./mvnw -Dtest=MunicipalGeoJsonValidationTest,GeoJsonCatalogParserTest,UrbanCatalogIntegrationTest,ModularityTests test`.
Datos reales siguen pendientes: no se presentan estas pruebas como verificación
contra el Ayuntamiento.
