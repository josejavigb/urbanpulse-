# Plan · 001 · Distancias geográficas para activos próximos

Spec: [spec.md](spec.md), aprobada en el chat el 2026-10-27.
Issue: [#69](https://github.com/josejavigb/urbanpulse-/issues/69).
Rama: `feature/geo-distance`, desde `develop`.
Estado del plan: aprobado e implementado en el chat el 2026-10-27.

## Pasos

### 1. Validar coordenadas WGS84 (15–30 minutos)

- Antes del primer cambio de código, ejecutar `./mvnw -B verify` para comprobar
  el estado previo. Requiere Docker disponible para Testcontainers. Si falla por
  una causa ajena, parar y comunicarla, sin modificar archivos de compañeros.
- Ficheros nuevos:
  - `src/main/java/com/urbanpulse/backend/shared/geo/GeoPoint.java`.
  - `src/test/java/com/urbanpulse/backend/shared/geo/GeoPointTest.java`.
- Implementar el record con validación en el constructor compacto: valores
  finitos, latitud en [−90, 90] y longitud en [−180, 180]. Rechazar entradas
  inválidas con `IllegalArgumentException`, sin normalizar valores.
- Tests JUnit y AssertJ, sin Spring: conservación de coordenadas de Málaga,
  límites válidos y rechazo de valores fuera de rango, NaN e infinitos en ambos
  ejes. Usar pruebas parametrizadas para cubrir los casos de entrada.
- Verificar: `./mvnw -B -Dtest=GeoPointTest test`.
- [x] Hecho: `GeoPointTest`, 16 pruebas, sin fallos ni errores.

### 2. Calcular distancias Haversine (30–60 minutos)

- Ficheros nuevos:
  - `src/main/java/com/urbanpulse/backend/shared/geo/GeoDistance.java`.
  - `src/test/java/com/urbanpulse/backend/shared/geo/GeoDistanceTest.java`.
- Implementar una utilidad final, con constructor privado, método estático
  `distanceMeters` y radio terrestre 6 371 008,8 m. Validar puntos no nulos,
  convertir grados a radianes y limitar el valor intermedio a [0, 1] para evitar
  NaN por redondeo. No introducir dependencias ni configuración Spring.
- Tests independientes de la implementación, con resultados conocidos y
  propiedades: identidad, simetría, no negatividad, un grado de latitud,
  antimeridiano, antípodas, polos y argumentos nulos. Comprobar también que las
  distancias de los casos válidos son finitas y no superan media circunferencia.
- Respetar las tolerancias numéricas de la spec; no exigir igualdad exacta en
  los polos ni comparar contra una copia de la fórmula en los tests.
- Verificar:
  `./mvnw -B -Dtest=GeoPointTest,GeoDistanceTest,ModularityTests test`.
- [x] Hecho: 37 pruebas geo y 2 de arquitectura, sin fallos ni errores.

### 3. Verificar y preparar la revisión (15–30 minutos)

- No modificar el test de arquitectura existente: ejecutarlo con los nuevos
  tipos para comprobar que no se rompen las fronteras.
- Ejecutar `./mvnw -B verify`, sin desactivar pruebas ni omitir fallos. Registrar
  aquí el resumen real y comparar cualquier fallo con el estado previo.
- Actualizar solo `spec.md` y este `plan.md` con estado y evidencia cuando los
  pasos estén comprobados. La spec pasa a `implementada` únicamente al terminar.
- Revisar cada archivo nuevo, `git diff --check`, `git diff` y
  `git ls-files --others --exclude-standard`; los archivos sin seguimiento no
  aparecen en el diff normal y también deben inspeccionarse.
- Proponer commits pequeños por finalidad, en inglés:
  `docs(urbancontext): specify geographic distance calculation`,
  `feat(urbancontext): validate WGS84 coordinates` y
  `feat(urbancontext): calculate Haversine distances`.
  Revisar el contenido exacto antes de cada commit. No hacer commit ni push
  hasta que la persona lo solicite, conforme a AGENTS.md.
- [x] Hecho: revisión local y suite completa en verde. Commit, push y PR pendientes.

## Verificación final

- [x] Suite completa con compilación desde cero en verde:
  `Tests run: 439, Failures: 0, Errors: 0, Skipped: 0`; `BUILD SUCCESS`.
- [x] Criterios de la spec cubiertos:
  - 1 → `GeoPointTest.constructor_validCoordinates_preservesBothAxes`.
  - 2 → `GeoPointTest.constructor_invalidLatitude_throwsIllegalArgument` y
    `constructor_invalidLongitude_throwsIllegalArgument`.
  - 3 → `GeoDistanceTest.distanceMeters_samePoint_returnsZero`.
  - 4 → `GeoDistanceTest.distanceMeters_validPoints_isSymmetricFiniteAndWithinHalfCircumference`.
  - 5 → `GeoDistanceTest.distanceMeters_oneDegreeLatitude_returnsExpectedMeters`.
  - 6 → `GeoDistanceTest.distanceMeters_acrossAntimeridian_usesShortArc`.
  - 7 → `GeoDistanceTest.distanceMeters_antipodes_returnsHalfCircumference` y
    `distanceMeters_validPoints_isSymmetricFiniteAndWithinHalfCircumference`.
  - 8 → `GeoDistanceTest.distanceMeters_samePoleDifferentLongitudes_returnsApproximatelyZero`.
  - 9 → `GeoDistanceTest.distanceMeters_nullFirstPoint_throwsIllegalArgument` y
    `distanceMeters_nullSecondPoint_throwsIllegalArgument`.
  - 10 → `ModularityTests.modules_currentStructure_respectBoundaries` existente.
- [x] Solo código y pruebas de `shared.geo`, más documentación propia de P5.
- No aplica regenerar OpenAPI: no cambia HTTP.
- No aplica actualizar C4 ni ADR: la utilidad ya está prevista en ADR-0006.
- No aplica ejecutar pruebas de frontend: esta entrega no lo modifica.

## ¿Qué haría fallar esto?

- Intercambiar los ejes o aceptar NaN → tests de coordenadas asimétricas y entradas
  inválidas en cada eje.
- Olvidar radianes o devolver kilómetros → test de un grado de latitud.
- Tomar el arco largo al cruzar el antimeridiano → caso de ±179,9°.
- Redondeo fuera de [0, 1] → casos de antípodas y comprobación de valores finitos.
- Romper las fronteras → `ModularityTests` y suite completa.

## Riesgos y notas

- Verificación del entorno: la primera ejecución ordinaria falló por DNS porque
  Maven no tomaba el proxy del entorno. La ejecución con proxy pasó 402 pruebas
  previas, pero reutilizó clases compiladas. Al añadir código se detectó que
  el Java 21 preinstalado era solo un runtime, sin compilador.
- Se preparó un JDK 17 en `/tmp/urbanpulse-jdk17` y ajustes Maven en
  `/tmp/urbanpulse-maven-settings.xml`, ambos fuera del repositorio. Se mantuvo
  la validación TLS usando el almacén de certificados del sistema. Ejecución final:

  ```bash
  JAVA_HOME=/tmp/urbanpulse-jdk17 \
  MAVEN_OPTS="${MAVEN_OPTS:-} -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts" \
  ./mvnw -s /tmp/urbanpulse-maven-settings.xml -B clean verify --no-transfer-progress
  ```

- Evidencia local de esta sesión: `/tmp/urbanpulse-geopoint.log` (16 pruebas),
  `/tmp/urbanpulse-geo.log` (39 pruebas) y `/tmp/urbanpulse-final.log`
  (439 pruebas, compilación desde cero, `BUILD SUCCESS`). Los archivos temporales
  no se incluyen en Git.

- Toda la implementación pertenece a P5. No se modifican `incidents`, `identity`,
  `lifecycle`, `search`, el resto de `shared`, `pom.xml` ni el frontend.
- Si una prueba falla por un problema previo o falta infraestructura, se informa
  y se detiene el avance, sin alterar el código ajeno para resolverlo.
- Antes de una PR no trivial, AGENTS.md exige una entrada en `[Unreleased]` de
  `CHANGELOG.md`. Como es un archivo compartido y el usuario ha limitado los
  cambios a P5, esta fase no lo modifica. Se presentará la entrada concreta para
  autorización antes de preparar la PR.
- La Issue tiene responsable, labels y milestone 2; añadirla al Project UrbanPulse
  sigue pendiente porque el conector disponible no ofrece esa operación.
- El mapa RF08 de P4 no forma parte de esta Issue. Cuando corresponda una
  visualización propia de P5, se usará Leaflet según ADR-0012.
