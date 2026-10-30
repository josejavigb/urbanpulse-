# Informe de cierre técnico de P5 v1

Corte: 30/10/2026. Base comprobada: develop `90f498d260c1ab3e2f36fbd349e22a473f00815c`,
merge de #116. Issue documental #91 / PR #92. Este informe sustituye el inventario
histórico de #90; no convierte una prueba sintética en validación municipal real.

## 1. Dictamen

La implementación propia de P5 v1 está técnicamente terminada e integrada en
develop: geometría compartida, catálogos, contexto asíncrono persistido, calidad,
recuperación de eventos, asociación explícita y mapa contextual Leaflet de Málaga.
Las adaptaciones a roles, permisos, auditoría y contrato general están resueltas.
No quedan PR funcionales de P5 abiertas al corte; #92 contiene este cierre.

La aceptación completa de la aplicación sigue pendiente de montaje desde la
sesión/navegación del equipo, verificaciones externas y pruebas conjuntas.
Esto no justifica ampliar la v1 ni implementar código de otros bloques.

Fuera del alcance: RF08 (P4), RF25, geocodificación, meteorología, modelos/RAG,
backfill automático, reintentos periódicos y purga del registro de publicaciones.

## 2. Requisitos, funcionalidad y pruebas

| RF | Implementación incorporada | Issues / PR | Pruebas principales |
|---|---|---|---|
| RF21: barrio y distrito | Pertenencia Polygon/MultiPolygon, huecos y límites ambiguos; importación y fotografía territorial persistida | #71/#73, #72/#75, #74/#77, #81/#83 | GeoTerritoryTest, GeoJsonCatalogParserTest, MunicipalGeoJsonValidationTest, ContextResolverTest, UrbanContextIntegrationTest |
| RF22: activo próximo | WGS84, Haversine en metros, prefiltro conservador, candidatos ordenados, selección explícita persistida y 409 ante conflicto concurrente | #69/#70, #71/#73, #74/#77, #84/#85, #78/#116 | GeoPointTest, GeoDistanceTest, GeoTerritoryTest, UrbanContextConcurrencyTest, UrbanContextOperatorConcurrencyTest, UrbanContextHttpIntegrationTest, UrbanContextAuthenticatedHttpTest; ConnectedUrbanContext.test.tsx |
| RF23: contexto externo | Catálogos municipales optativos, validación estricta GeoJSON, reemplazo transaccional, conservación de última copia, procedencia/ingesta/caducidad/calidad | #72/#75, #74/#77, #81/#83 | GeoJsonCatalogParserTest, MunicipalGeoJsonValidationTest, UrbanCatalogIntegrationTest, ContextResolverTest |
| RF24: vista del operador | Consulta/selección HTTP protegida, panel conectado, Leaflet centrado en Málaga, fuentes/calidad/candidatos; lista/coordenadas si faltan teselas | #76/#79, #78/#116 | UrbanContextOperatorServiceTest, UrbanContextControllerTest, UrbanContextHttpIntegrationTest, UrbanContextAuthenticatedHttpTest; UrbanContextPanel.test.tsx, ConnectedUrbanContext.test.tsx, ContextMap.test.tsx |
| RF26: degradación controlada | Alta sin descargar fuentes, consumo asíncrono tras commit, idempotencia, registro JDBC y recuperación al reiniciar | #74/#77, #80/#82, #81/#83, #84/#85 | UrbanContextIntegrationTest, UrbanCatalogIntegrationTest, UrbanContextEventRecoveryTest, UrbanContextRestartIntegrationTest, UrbanContextConcurrencyTest, UrbanContextOperatorConcurrencyTest |

RF21/RF23 tienen implementación y pruebas locales completas; su exactitud con
campos y ubicaciones municipales reales no está certificada. RF24 funciona en
la entrada propia de P5; su montaje en la navegación común requiere coordinación.

Los tests Java anteriores están en
`src/test/java/com/urbanpulse/backend/urbancontext/` y
`src/test/java/com/urbanpulse/backend/shared/geo/`; los de UI, en
`frontend/src/features/urbancontext/`. Las comprobaciones comunes son
`ModularityTests` y `OpenApiContractTest`, sin contrato HTTP paralelo.

## 3. Issues y PR: estado contrastado con GitHub

| Issue | PR | Entrega | Estado al corte |
|---|---|---|---|
| #69 | #70 | GeoPoint WGS84 y Haversine | Integrada; Issue cerrada |
| #71 | #73 | Prefiltro geográfico y polígonos | Integrada; Issue cerrada |
| #72 | #75 | Catálogos municipales | Integrada mediante #73; Issue aún abierta |
| #74 | #77 | Contexto por evento asíncrono | Integrada mediante #73; Issue aún abierta |
| #76 | #79 | Panel y mapa Leaflet aislado | Integrada; Issue cerrada |
| #80 | #82 | Registro JDBC y recuperación tras reinicio | Integrada; Issue cerrada |
| #81 | #83 | Validación GeoJSON y rollback | Integrada a través de #82; Issue aún abierta |
| #84 | #85 | Conflictos e idempotencia concurrente | Integrada; Issue cerrada |
| #78 | #116 | Contexto protegido y mapa conectado de Málaga | Integrada; Issue cerrada |
| #91 | #92 | Informe de cierre e integración final | Abierta; pendiente de revisión e integración |

#75/#77 se fusionaron en una rama intermedia, y #83 en la de #82: su código llegó
a develop, aunque GitHub mantiene #72/#74/#81 abiertas. Es una regularización
administrativa pendiente del equipo, no falta de implementación. No se han
cerrado manualmente esas Issues ni se afirma sincronizado el Project.

#90 está cerrada **sin merge**. Fue sustituida por #116 y no cuenta como entrega
integrada. Las antiguas bases encadenadas ya no son dependencias pendientes.

## 4. Dependencias resueltas y coordinación pendiente

| Dependencia | Estado / uso por P5 |
|---|---|
| P1 login/JWT y fachada de roles #66 | Disponibles en develop; HTTP con JWT real probado |
| P1 permisos comunes #89 | requireAnyRole(OPERATOR) antes de acceder a datos; ForbiddenException común; ADMIN no hereda OPERATOR |
| Compatibilidad springdoc #88 y contrato general #101 | Integradas; docs/api/openapi.json y test general; tipos P5 derivados de ese contrato |
| Auditoría P1 #103 | Integrada; evento público AuditableAction en la transacción, solo si cambia la selección |
| P2 IncidentCreated | Evento público consumido tras commit; sin usar repositorios ni entidades internas de P2 |
| P2 #117/#118 | Incorporadas en la base de #116; acceso de personal y categoría por catálogo compatibles con la suite |
| Sesión/navegación común | Montaje por sus responsables, pendiente de aceptación integrada |
| P3/P4 | Sin dependencia funcional de P5 hacia sus servicios; coordinación para aplicación/eventos y pruebas conjuntas |

Los ajustes pedidos por Ignacio están incorporados: auditoría con
`resourceType=INCIDENT`, `resourceId=incidentId` y acción
`URBAN_CONTEXT_ASSET_SELECTED`; el actor se resuelve una vez tras el permiso,
antes de leer o guardar. Repetir la selección no genera auditoría nueva.

Los mocks de CurrentUserService en tests de eventos/reinicio se conservan como
aislamiento de la frontera de identidad. No simulan IncidentService ni los
repositorios del flujo. Los tests separados de JWT real permanecen activos.

No hay dependencias de PR ajenas que bloqueen el código propio de P5 al corte.
La coordinación de navegación y la aceptación conjunta no se dan por hechas.

## 5. Evidencia ejecutada y límites

- Cabeza funcional integrada de #116:
  `6e5bccf3a0be52b419febbb769516c156a16001a`, sobre develop `38b45fc`.
- Suite completa: **1044 pruebas backend, 0 fallos, 0 errores, 0 omitidas;
  BUILD SUCCESS**, Java 17 y PostgreSQL 16 Testcontainers.
- 17 pruebas focalizadas de operador/JWT/auditoría/concurrencia/contrato/fronteras.
  Regresión nueva roja antes del arreglo (3 fallos de 7) y verde después.
- 23 pruebas UI; lint y builds general/P5 correctos; tipos generados sin cambios.
- [CI general de esa cabeza](https://github.com/josejavigb/urbanpulse-/actions/runs/41088837172):
  success. [UI P5](https://github.com/josejavigb/urbanpulse-/actions/runs/41088837461): success.
- Revalidación local de esta actualización documental sobre develop 90f498d:
  **1044 pruebas, 0 fallos, 0 errores, 0 omitidas; BUILD SUCCESS**. Solo cambia
  documentación propia y changelog; contrato y código coinciden con esa base.
- Chromium 1440/360 contra JAR y PostgreSQL desechable de la cabeza anterior
  `48afb9b`: alta 201, contexto asíncrono, JWT real, ciudadano rechazado, operador
  autorizado, selección persistida, auditoría única, dos marcadores y Ver Málaga,
  sin errores JavaScript/overflow/token persistido. Esa prueba precede al cambio
  de filtro de auditoría; no se atribuye a la cabeza posterior. Las capturas del
  runbook son igualmente evidencia de preparación, no del mapa base real.

Los recuentos son acumulados de la aplicación al corte, no pruebas nuevas
exclusivas de P5; no se suman entre entregas. El resultado futuro de todos los
bloques debe comprobarse en el develop que realmente los reúna.

## 6. Pendientes externos y límites documentados

Las únicas verificaciones externas aplazadas por el usuario son:

| Verificación | Criterio de cierre |
|---|---|
| datosabiertos.malaga.eu | Descargar recursos oficiales, confirmar campos/CRS/ejes, importar en BD de pruebas, contrastar barrios/distritos/paradas con puntos conocidos, repetir sin duplicados y comprobar conservación ante fallo |
| Teselas OpenStreetMap | Descarga y visualización real de Málaga en móvil/escritorio, atribución, zoom, marcadores y Ver Málaga; sin errores ni overflow |

La red del entorno ha denegado esos destinos. No se cambia el repositorio para
sortearlo ni se da una fixture por dato municipal. La importación permanece
desactivada por defecto hasta verificar acceso y mapeos; seguir
`fuentes-municipales.md`. El fallback sin teselas sí está probado con abort
deliberado; eso no valida una descarga real.

D-UC1 está cerrada (registro JDBC). D-UC2 está cerrada con #116 (roles, HTTP y
mapa conectado). D-UC3 continúa pendiente externa. D-UC4 conserva observedAt
desconocido si la fuente no aporta fecha fiable; ingesta no equivale a observación
municipal. D-UC5 conserva la ausencia de backfill de incidencias anteriores.

La entrega de eventos es al menos una vez y recupera pendientes al arrancar.
Todos los consumidores deben ser idempotentes. No hay reintentos periódicos ni
purga automática prometidos por esta v1.

## 7. Orden de integración y pasos del equipo

Las entregas funcionales ya están en develop. Su orden lógico fue geometría
(#70/#73), catálogos/contexto (#75/#77), vista (#79), registro/validación
(#82 con #83), concurrencia (#85) y mapa conectado (#116). Ya no hace falta
rebasar esas ramas ni abrir una segunda PR del mapa.

1. Revisar e integrar #92 con CI verde y aprobación vigente; no se autoriza su
   merge por este informe. Es la única PR pendiente de cierre de P5 al corte.
2. Regularizar Issues #72/#74/#81 y estado del Project con sus responsables,
   comprobando que sus PR intermedias están contenidas en develop.
3. El responsable de frontend monta ConnectedUrbanContext con incidentId y token
   de la sesión real. No añadir otro login ni persistir el token en P5; desmontar
   al logout y comprobar cambios de incidente/token y expiración.
4. Mantener /api bajo el mismo origen en despliegue; la entrada propia
   urban-context-live.html sirve para revisión local. La preview
   urban-context.html es sintética y no sustituye la navegación final.
5. Ejecutar aceptación conjunta sobre el develop resultante y registrar evidencia.
6. Cuando haya acceso, completar ambas verificaciones externas y registrar
   campos/fechas/resultados antes de activar la importación municipal real.

El contrato general ya incluye P5; ante cambios futuros, regenerarlo con
OpenApiContractTest y después los tipos P5. No mantener otro snapshot HTTP ni
editar manualmente el generado. P5 no modifica App.tsx, login ni formularios ajenos.

## 8. Pruebas después de juntar P1, P2, P3, P4 y P5

Esta lista es aceptación de equipo pendiente, no afirmación de una ejecución
completa con todos los RF de los cinco bloques ya entregados.

| Recorrido | Resultado esperado |
|---|---|
| Arranque con BD nueva y existente | Flyway sin migraciones editadas, Hibernate validate, OpenAPI y fronteras correctos |
| Login, sesión y permisos | Ciudadano crea; operador consulta/asocia; roles ajenos 403; token ausente/inválido/expirado 401; logout sin token ni contexto anterior |
| Alta y contexto | Categoría de catálogo según contrato P1/P2, posición y adjunto; 201/Location sin descarga externa; contexto tras commit y estado pendiente utilizable |
| Rollback y consumidores | Sin fotografía/publicación tras rollback; fallo de un listener no bloquea alta ni duplica efectos de otros |
| Fuentes municipales | Puntos conocidos de Málaga con barrio/distrito correctos; límites ambiguos visibles; candidatos en metros, sin asociación automática |
| Fuentes indisponibles | Sin copia UNAVAILABLE; copia fallida/caducada DEGRADED; alta sigue 201; no inventar territorio ni fecha |
| Asociación y auditoría | Persistencia tras recargar; una auditoría INCIDENT por cambio real; repetición sin duplicados |
| Concurrencia y reinicio | Una selección gana y otra recibe 409; UI obliga a revisar; pendientes JDBC recuperados sin duplicar efectos |
| Ciclo de vida P3 | Estados, motivos, asignaciones/prioridad/notificaciones según sus specs; P5 no modifica esas decisiones |
| Consulta/mapa/duplicados P4 | Filtros y permisos de P4; abrir cada incidencia muestra su propio contexto; reutilización de shared.geo |
| Móvil y red | 360 px/escritorio; teselas reales y atribución; fallback con lista/coordenadas; reintento y cambio de sesión sin datos viejos |
| Contrato y suites | Backend completo, OpenApiContractTest/ModularityTests, tipos reproducibles, pruebas UI, lint y builds sobre el develop final |

Ante un fallo ajeno: registrar evidencia y coordinar con su dueño; no modificar
su bloque ni debilitar tests. Los pendientes anteriores limitan la aceptación
integrada, no añaden funcionalidades nuevas a P5.
