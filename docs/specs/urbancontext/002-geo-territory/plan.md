# Plan · 002 · Geometría territorial

Issue #71; rama `feature/geo-territory`, sobre `feature/geo-distance` según
excepción de PR encadenadas autorizada. Revisión humana final delegada.

1. [x] `shared/geo/GeoBoundingBox.java` y constante de paquete en `GeoDistance`.
   Pruebas: círculos y extremos en `GeoTerritoryTest`.
2. [x] `shared/geo/GeoPolygon.java`, ray casting y copia defensiva.
   Pruebas: anillos, huecos, concavidad y bordes en `GeoTerritoryTest`.
3. [x] Pruebas focalizadas: 53 pruebas, 0 fallos, 0 errores, incluidos los tests
   de arquitectura. Comando: `./mvnw -Dtest=GeoTerritoryTest,GeoDistanceTest,GeoPointTest,ModularityTests test`.
4. [x] Suite completa: 453 pruebas, 0 fallos, 0 errores; BUILD SUCCESS.
   Diff revisado, commits pequeños y PR encadenada.

No hay cambios HTTP ni arquitectura que requieran OpenAPI o C4. Solo código
P5, pruebas, spec y una entrada propia de P5 en el changelog.
