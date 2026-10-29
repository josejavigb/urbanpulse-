# Informe de cierre técnico y preparación de integración de P5

## Actualización del 29 de octubre de 2026: borrador pendiente del cierre

Revisados GitHub, los comentarios de los compañeros y `origin/develop` (`7338e41`).
La PR #92 se mantiene para el final de P5, como solicita su revisión; resolver su
conflicto no significa que el bloque esté integrado ni que este informe sea final.

- #70, #73, #75, #77 y #79 ya están en develop. #77 fue aprobada y fusionada.
- #66, #88 y #89 también están en develop. La Issue #39 está cerrada: el contrato
  general llegó con #101 y ya incluye los endpoints de lifecycle de #106.
- #83 se fusionó en la rama de #82, pero esa rama aún no está en develop.
- #82 sigue abierta contra develop y requiere los ajustes de su revisión:
  propiedades globales de eventos en application.yml, retirada del workflow
  backend duplicado y documentación de las responsabilidades compartidas.
- #85 sigue abierta sobre #82; debe actualizarse después. La prioridad es
  #82 → #85 → nueva entrega del mapa contra develop → cierre de #92.
- #90 está cerrada sin fusionar. Su código y evidencia son una referencia
  histórica: no constituyen una entrega integrada ni una PR definitiva vigente.
- En la futura entrega del mapa, P5 debe consumir requireAnyRole y el contrato
  OpenAPI general existentes. Los mocks de la fachada en tests de eventos no se
  retiran por ello: aíslan la identidad; las pruebas JWT reales siguen aparte.
- Datos municipales y teselas reales siguen pendientes de verificación externa.

No se ha identificado otra petición de cambios en las PR de P5 consultadas.
El inventario siguiente conserva el corte histórico de `3a4844f` y #90
(`2ac8b47`); sus estados pendientes y recuentos no describen el develop actual.
Se actualizará por completo cuando #82, #85 y la nueva entrega del mapa estén
integradas. No se abrirán nuevas PR solo para ir actualizando este informe.
Documento de cierre #91; sin merges automáticos.

## 1. Dictamen y límites del cierre

La implementación propia prevista para P5 v1 está preparada y probada en una
rama de integración aislada: geometría, catálogos, fotografía de contexto,
selección explícita, degradación, recuperación de eventos y panel Leaflet
conectado de Málaga. No hace falta ampliar funcionalidades para cerrar el bloque.

Esto permite cerrar la fase de implementación aislada, **no declarar completada
la aceptación integrada ni la validación municipal real**. Quedan adaptaciones
necesarias al permiso común de P1, al contrato general y a la sesión/navegación
del equipo. Se harán cuando sus bases estén en develop, dentro de P5 y con los
responsables de los puntos compartidos. Ninguna PR se fusiona por este informe.

En particular, el control actual de OPERATOR está probado por HTTP/JWT, pero
#89 propone el mecanismo común en el servicio. La adaptación final a ese patrón
es trabajo pendiente de P5, dependiente de P1, no una funcionalidad nueva.

No se incluyen RF08 (P4), RF25, meteorología, geocodificador, modelos o RAG.
Tampoco se añaden backfill, reintentos periódicos ni limpieza de publicaciones
sin un requisito aprobado: son límites documentados de la solución actual.

## 2. RF implementados y probados

| RF | Funcionalidad propia implementada | Issues | PR | Pruebas principales | Qué impide la aceptación final |
|---|---|---|---|---|---|
| RF21 | Barrio/distrito mediante Polygon/MultiPolygon, huecos y límites ambiguos; fotografía persistida | #71, #72, #74, #81 | #73, #75, #77, #83 | GeoTerritoryTest, GeoJsonCatalogParserTest, MunicipalGeoJsonValidationTest, ContextResolverTest, UrbanContextIntegrationTest | Contrastar campos y ubicaciones con cartografía municipal real |
| RF22 | WGS84, Haversine, prefiltro, candidatos ordenados, asociación explícita persistida y conflicto 409 | #69, #71, #74, #78, #84 | #70, #73, #77, #90, #85 | GeoPointTest, GeoDistanceTest, GeoTerritoryTest, UrbanContextIntegrationTest, UrbanContextConcurrencyTest, UrbanContextControllerTest, UrbanContextHttpIntegrationTest, UrbanContextAuthenticatedHttpTest; ConnectedUrbanContext.test.tsx | Integrar dependencias, adoptar permiso común y comprobar catálogo real |
| RF23 | Importador municipal optativo; reemplazo transaccional; procedencia, ingesta, caducidad y calidad | #72, #74, #81 | #75, #77, #83 | GeoJsonCatalogParserTest, MunicipalGeoJsonValidationTest, UrbanCatalogIntegrationTest, ContextResolverTest | Descarga real, propiedades territoriales y esquema EMT actual por verificar |
| RF24 | HTTP OPERATOR, 401/403; panel conectado, mapa inicial de Málaga, marcadores, candidatos, calidad y fuentes; contrato/tipos generados | #76, #78 | #79, #90 | UrbanContextControllerTest, UrbanContextAuthenticatedHttpTest, UrbanContextHttpIntegrationTest, UrbanContextOpenApiTest; UrbanContextPanel.test.tsx, ConnectedUrbanContext.test.tsx, ContextMap.test.tsx; Chromium | #66/#89, OpenAPI general #39, sesión/navegación del equipo y teselas reales |
| RF26 | Alta 201 sin llamadas externas; consumo tras commit; calidad degradada/no disponible; idempotencia y publicaciones JDBC recuperadas al reiniciar | #74, #80, #81, #84 | #77, #82, #83, #85 | UrbanContextIntegrationTest, ContextResolverTest, UrbanCatalogIntegrationTest, UrbanContextEventRecoveryTest, UrbanContextRestartIntegrationTest, UrbanContextConcurrencyTest | Revalidar con todos los listeners P3/P4 y sus migraciones en develop |

Los tests usan PostgreSQL 16 real con Testcontainers para persistencia y flujos;
las fuentes de prueba son sintéticas. Los tests de geometría son unitarios.
`ModularityTests` verifica fronteras/ciclos, pero no sustituye el acuerdo de
arquitectura sobre las dependencias permitidas.

## 3. Issues y PR de P5 pendientes

Todas las Issues funcionales de esta tabla siguen abiertas. Todas las PR siguen
abiertas y sin merge; #90 es borrador. Una PR abierta no implica que carezca de
revisiones: el revisor debe comprobar la aprobación vigente del último diff.

| Orden | Issue | PR | Rama | Base actual | Evidencia de la entrega / CI observado en su último SHA |
|---|---|---|---|---|---|
| 1 | #69 | [#70](https://github.com/josejavigb/urbanpulse-/pull/70) | feature/geo-distance | develop | 439 pruebas históricas; CI success en f286b7a |
| 2 | #71 | [#73](https://github.com/josejavigb/urbanpulse-/pull/73) | feature/geo-territory | feature/geo-distance | 453 pruebas históricas; sin workflow observado para su SHA |
| 3 | #72 | [#75](https://github.com/josejavigb/urbanpulse-/pull/75) | feature/urban-catalogs | feature/geo-territory | 460 pruebas históricas; sin workflow observado para su SHA |
| 4 | #74 | [#77](https://github.com/josejavigb/urbanpulse-/pull/77) | feature/incident-urban-context | feature/urban-catalogs | 468 históricas; ajuste 235467e con 4 focalizadas; sin workflow observado para su SHA |
| 5 | #76 | [#79](https://github.com/josejavigb/urbanpulse-/pull/79) | feature/urban-context-view | feature/incident-urban-context | 11 UI, lint/builds, Chromium; CI UI success |
| 6 | #80 | [#82](https://github.com/josejavigb/urbanpulse-/pull/82) | fix/urban-context-event-recovery | feature/urban-context-view | 471 históricas; ajuste e885e90 con 7 focalizadas; CI backend success |
| 7 | #81 | [#83](https://github.com/josejavigb/urbanpulse-/pull/83) | fix/municipal-catalog-validation | fix/urban-context-event-recovery | 483 históricas; CI backend success |
| 8 | #84 | [#85](https://github.com/josejavigb/urbanpulse-/pull/85) | fix/urban-context-concurrency | fix/municipal-catalog-validation | 485 históricas; CI backend success |
| 9 | #78 | [#90](https://github.com/josejavigb/urbanpulse-/pull/90) | feature/urban-context-integration | feature/urban-context-dependencies | 570 backend, 23 UI, lint/builds y Chromium; ambos CI success |

Los recuentos son acumulados de la suite disponible en cada entrega, **no tests
nuevos exclusivos de P5 ni evidencia de la futura aplicación P1–P5 completa**.
No hay que sumar estas cifras. Las ramas encadenadas sin workflow deben tener
CI nuevo y revisión al actualizarse contra develop.

Los mocks de CurrentUserService ya están llevados a #77 y #82. La regresión
antigua con JWT real produjo 1 fallo 201/401 y 4 errores UnauthenticatedException
en 7 pruebas. Después: 4/7 focalizadas según rama y suite combinada de 570 en
verde. No se simulan IncidentService ni repositorios; las pruebas separadas de
JWT real de #90 permanecen activas.

Evidencia remota relevante:

- [#90 backend](https://github.com/josejavigb/urbanpulse-/actions/runs/40595756745), [#90 UI/tipos/lint/builds](https://github.com/josejavigb/urbanpulse-/actions/runs/40595756809).
- [#82 después del ajuste JWT](https://github.com/josejavigb/urbanpulse-/actions/runs/40596966198).
- Capturas y arranque: `009-connected-context/uso-local.md` y `screenshots/` en #90.

## 4. Dependencias de otros bloques y responsables

| Dependencia | Estado observado | Efecto sobre P5 | Acción al llegar a develop / responsable |
|---|---|---|---|
| P1 #65, login/JWT | Fusionada; contenida en develop 3a4844f | DevCurrentUserService ya no existe en develop; JWT_SECRET obligatorio | Conservar mocks P5 en #77/#82 y tests JWT reales de #90 |
| P1 #66, fachada de roles | Abierta | #90 usa CurrentUserService.currentUserRoles; disponible solo en su combinación aislada | Actualizar desde develop cuando se integre; P1 conserva su fachada |
| P1 #89 / Issue #42, permiso común | Abierta | RequireAnyRole y ForbiddenException comunes sustituyen el chequeo/403 propios | P5 adapta solo sus acciones HTTP de consulta/selección en el servicio; comprobar verify(requireAnyRole) y 401/403 reales. Enrich asíncrono no exige usuario |
| P1 #88 / Issue #39 parcial | Abierta | Misma corrección springdoc 3.0.3 ya usada por #90 | Conservar la versión aprobada al reconstruir #90; evitar duplicar el arreglo. #88 NO entrega el snapshot general |
| P1 Issue #39, contrato general | Abierta, sin entrega general identificada | P5 tiene snapshot generado acotado y tipos propios, no el contrato general de ADR-0008 | Coordinar inclusión de rutas/schemas P5 en docs/api/openapi.json; acordar ruta de tipos/scripts/CI con P1 y frontend |
| P2 IncidentCreated | Ya disponible en develop | Única dependencia funcional de P5 hacia incidencias | Mantener firma/id/coordenadas/fecha y publicación transaccional; revalidar alta real con P2 |
| Sesión y navegación frontend | Integración compartida por acordar, sin PR concreta confirmada | Entrada P5 funcional aislada; App.tsx y login ajenos no modificados | Responsable frontend monta ConnectedUrbanContext con id y token de sesión; P5 adapta solo su componente si hace falta |
| Acuerdo modular y eventos compartidos | Revisión del equipo pendiente | La entrada HTTP P5 usa identidad; #82 activa registro JDBC para todos los listeners | Responsables de arquitectura validan dependencia pública identity y convención en ADR/C4/AGENTS; revisar registro con P3/P4. P5 no reescribe esos documentos ajenos |

No hay dependencia funcional directa de P5 sobre servicios de P3 o P4. Sí hace
falta una prueba conjunta porque comparten aplicación, eventos, BD y frontend.
El catálogo P1 #67 no bloquea P5; lo que cambie del alta se coordina con P2.
No se asume una PR de sesión, navegación o snapshot general que no se haya identificado.

## 5. Verificaciones externas y criterios de salida

Estas verificaciones pueden hacerse antes de los merges si hay red y una base
de pruebas. No están bloqueadas por #66: son una categoría distinta.

| Pendiente | Trabajo necesario | Criterio verificable de cierre |
|---|---|---|
| datosabiertos.malaga.eu | Seguir fuentes-municipales.md: descargar GeoJSON oficiales, revisar campos, CRS/orden de ejes y propiedades configuradas; importar en PostgreSQL de pruebas | Identificadores/nombres reales, barrios/distritos contrastados con puntos conocidos dentro/fuera/límites; paradas y distancias comprobadas; segunda importación sin duplicados |
| Fallo/recuperación municipal | Interrumpir o invalidar una importación real en la base de pruebas y recuperar la fuente | Se conserva el catálogo previo, cambia calidad/fechas según política; una nueva incidencia sigue devolviendo 201 |
| OpenStreetMap | Permitir a.tile.openstreetmap.org, b.tile.openstreetmap.org y c.tile.openstreetmap.org | Teselas reales de Málaga, atribución, zoom, marcadores y Ver Málaga en escritorio/móvil; sin errores de consola ni overflow |
| Alternativa sin teselas | Ya probada en Chromium con abort deliberado; repetir en aplicación conjunta | Lista, coordenadas, consulta y selección siguen utilizables |

La red municipal estaba denegada con 403 y el usuario autorizó dejar pendiente
la verificación real. No se ha vuelto a certificar acceso ni se da por resuelto.
La importación está desactivada por defecto hasta validar los campos reales.
Las capturas de #90 son de un activo sintético en una base desechable, con
fallback de teselas; no prueban un mapa base ni cartografía municipal descargados.

observedAt desconocido sigue null: no se inventa una fecha. La caducidad de 48 h
es local y no garantiza actualidad municipal. Se conserva esta semántica.

## 6. Orden recomendado de integración

Cadena P5: **#70 → #73 → #75 → #77 → #79 → #82 → #83 → #85 → #90**.
P1 #65 ya está integrada. #66 y #89 deben estar en develop antes de la adaptación
y PR definitiva de #90; se recomienda integrar también #88 antes de reconstruirla.
El contrato general #39 se coordina para cerrar la integración contractual; no
bloquea la revisión de geometría, importación o persistencia.

1. Revisar cada entrega contra su spec y exigir CI verde del diff actualizado y
   al menos una revisión, según AGENTS. No dar por aprobado el último diff por
   un CI de una base antigua. Este informe no autoriza merges automáticos.
2. Tras fusionar una base por una persona autorizada, actualizar develop y la
   siguiente rama. Conservar los commits de mocks de #77/#82.
3. Mantener #90 como borrador de integración hasta que el diff definitivo incluya
   solo P5 y ajustes compartidos acordados. No fusionar la rama temporal
   feature/urban-context-dependencies como sustituto de las PR de los compañeros.
4. Aplicar las adaptaciones P5 necesarias a #89 y #39. No añadir funciones nuevas.
5. Verificación real y pruebas conjuntas antes de declarar aceptación final.

## 7. Actualización de ramas sin rehacer trabajo

Antes de cada actualización, guardar SHA de cabeza, base y punto de bifurcación
verificado, además de una referencia de respaldo local de la rama. No borrar
ramas remotas, reescribir trabajo compartido o forzar push sin acuerdo.

Si los merges conservan la ascendencia, actualizar la rama y dirigir la PR a
develop cuando su diff quede limitado a su entrega. Si la base se integró con
squash/rebase, cambiar solo el destino de la PR puede volver a mostrar commits
anteriores: trasladar únicamente la diferencia de la entrega.

Ejemplo orientativo para #73, después de que #70 esté realmente integrada, con
árbol limpio y referencias remotas conservadas (no ejecutado por este informe):

```bash
git fetch origin
git branch backup/p5-geo-territory origin/feature/geo-territory
p5_previous_base=$(git merge-base origin/feature/geo-territory origin/feature/geo-distance)
git switch -c feature/geo-territory-final origin/feature/geo-territory
git rebase --onto origin/develop "$p5_previous_base" feature/geo-territory-final
git diff --stat origin/develop...HEAD
```

Verificar primero que ese punto representa la dependencia ya integrada; si hay
commits propios intercalados, seleccionar los commits de la entrega con revisión
manual en una rama nueva desde develop. No copiar carpetas enteras ni repetir
migraciones. Si una rama ya tiene una PR con diff limpio, conservarla; una PR
nueva solo es necesaria cuando se reconstruye la rama y no puede reutilizarse
la existente sin reescrituras acordadas. Referenciar la Issue y PR originales.

Para #90, la base temporal `5c4ff57` combina P5 previa y P1 #66. Tras integrar
las dependencias, partir de develop y trasladar solo sus commits propios:
`c2a4eff` (backend/contrato), `846e275` (UI), `a9de101` y `2ac8b47` (docs).
**No trasladar el merge 5c4ff57 ni la historia P1 como código propio.**
El resto de P5 llegará por sus PR; los mocks ya presentes no deben perderse ni
reaplicarse dos veces. Validar efectos, no solo si un cherry-pick sale vacío.

En conflictos: resolver únicamente P5. Si el conflicto implica cambios ajenos o
una decisión del contrato compartido, coordinar con su responsable; no aceptar
ours/theirs de forma indiscriminada. CHANGELOG debe conservar todas las entradas.
No editar migraciones aplicadas. Reconciliar pom.xml/lockfile solo en los cambios
compartidos acordados; mantener springdoc aprobado y las versiones ajenas.

Cuando #89 llegue: usar requireAnyRole(OPERATOR) al entrar en las acciones de
consulta/selección del servicio P5 y reutilizar ForbiddenException común. Mantener
enrich y la recuperación sin exigir una petición/token. Ajustar tests propios
para verificar la llamada (un mock de método void pasa por defecto) y errores.
Eliminar el 403 propio solo cuando el mecanismo común esté cubierto, sin debilitar
los tests. No implementar ni cambiar requireAnyRole dentro de identity.

Cuando llegue #39: integrar las rutas/schemas de P5 en el snapshot general,
conservar la unión correcta AssetSelection/null, generar tipos desde ese contrato
y ajustar adaptador/CI propios. Coordinar si se mantiene el snapshot acotado para
regresión o se sustituye con cobertura equivalente; no mantener dos contratos
HTTP independientes escritos a mano. El modelo de presentación puede seguir
siendo un adaptador y no sustituye el contrato generado.

Cuando llegue sesión/navegación: el responsable monta ConnectedUrbanContext con
incidentId/token. Comprobar cambio de incidencia, expiración/logout, permisos y
cancelación de consultas viejas. La entrada manual de token es de integración
local, no el flujo final de sesión del producto; la preview sintética permanece
separada. P5 no modifica el login ni App.tsx sin coordinación.

En cada actualización: ./mvnw -B verify; regeneración de tipos sin diff inesperado;
pruebas UI, lint, build principal y build:urban-context; CI y revisión nuevos.
El número de tests puede subir con otros bloques: no fijar 570 como total futuro.

## 8. Pruebas de aceptación conjuntas P1–P5

Lista a ejecutar cuando las implementaciones reales estén juntas; **no se afirma
que ya se haya ejecutado sobre todos los bloques completos**.

| Prueba conjunta | Resultado esperado / participantes |
|---|---|
| Base nueva y base existente | Flyway sin duplicados ni edición de migraciones, ddl-auto validate, arranque dev y volumen persistente; todos |
| Sesión y permisos | Login real; ciudadano registra; operador consulta/asocia; técnico/admin sin OPERATOR reciben 403; token ausente/inválido/expirado 401; logout sin datos de sesión anterior; P1 + frontend + P5 |
| Alta completa | Título, categoría según contrato P1/P2, posición manual/mapa/GPS con precisión y adjunto válido; 201 y Location; P1/P2. P5 no sustituye el formulario de alta |
| Evento confirmado | Después del commit llega contexto sin retrasar el alta; rollback no deja fotografía ni publicaciones; P2 + P5 |
| Fuentes reales | Puntos conocidos de Málaga producen barrio/distrito correctos; límites muestran ambigüedad; activos ordenados en metros y selección explícita persistida; P5 |
| Fuentes caídas | Sin copia, calidad UNAVAILABLE; copia caducada/fallida, DEGRADED; alta sigue 201; no se fabrican fuentes ni fechas; P2 + P5 |
| Fallos entre consumidores | Fallo de enriquecimiento no bloquea alta ni duplica efectos en lifecycle/search; verificar aislamiento de listeners/publicaciones de P3/P4/P5 con el equipo |
| Recuperación y concurrencia | Reiniciar con PostgreSQL conservado recupera publicación pendiente; duplicados no duplican datos; selecciones concurrentes conservan una ganadora y 409 controlado; P2 + P5 |
| Ciclo de vida | Validar/rechazar, prioridad con motivo, asignar, avanzar/resolver/cerrar/reabrir e historial/notificación conforme a spec P3; contexto no altera estados ni decisiones; P1/P2/P3 + P5 |
| Búsqueda, mapa y duplicados | RF08/consulta/duplicados de P4 conservan filtros y permisos; abrir una incidencia muestra su propio contexto; geo se reutiliza sin otra Haversine; P4 + P5 |
| Contrato completo | OpenApiContractTest detecta cambios; regenerar tipos no deja diferencias; clientes P2/P3/P4/P5 y ProblemDetail/code/requestId compatibles; todos |
| Móvil y red | 360 px, escritorio, teselas reales, atribución, controles y Ver Málaga; sin teselas se mantiene lista/selección; red fallida/reintento, doble clic y conflicto sin asociación automática; frontend + P5 |

Estas comprobaciones validan contratos existentes de cada responsable; no son
una orden para implementar P1–P4 desde P5. Ante un fallo ajeno, registrar evidencia
y coordinar con su dueño, sin arreglar ni desactivar sus tests.

## 9. Criterio de cierre definitivo y coordinación

P5 estará aceptado e integrado cuando: sus entregas revisadas estén en develop,
las adaptaciones a la fachada/permiso común estén verificadas, el contrato general
incluya P5 y sus tipos, la sesión/navegación use el componente, las verificaciones
municipales/teselas estén registradas y las pruebas conjuntas pertinentes pasen.

Las tareas de código restantes son adaptaciones de integración propias; las
fuentes, acceso de red, decisiones de arquitectura y montaje de la navegación
requieren otros responsables. No se promete cerrar estos puntos unilateralmente.
La gestión del Project UrbanPulse sigue pendiente por falta de operación del
conector; las Issues mantienen sus responsables/labels y no se cierran a mano.
