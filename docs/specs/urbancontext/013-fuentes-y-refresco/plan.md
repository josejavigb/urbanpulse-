# Plan propuesto · 013 · Fuentes y refresco

Spec: [spec.md](spec.md). Refs #243. Aprobado por Fernando en
[#402](https://github.com/josejavigb/urbanpulse-/pull/402#pullrequestreview-6528910636)
el 28/12/2026, con autorización explícita de comenzar por **paso 2** si sigue
pendiente la conformidad de Nacho a la biblioteca. Paso 1 sigue pendiente, sin
mover código; ADR-0017 no se marca accepted con una sola aprobación. No se
activa ningún proveedor ni se implementan contratos de 014 por esta excepción.

## 1. Único núcleo geo/parser y compilación reproducible

**Revisión pendiente del paso1 (28/12):** Nacho ha rechazado `libs/urban-data`
en [su revisión](https://github.com/josejavigb/urbanpulse-/pull/402#pullrequestreview-6531910680)
por el impacto en los builds. Propone copia por proceso y equivalencia con los
mismos fixtures/tests, con actualización de ADR-0006 y AGENTS.md por él. No se
acepta unilateralmente esa excepción ni se copia código: faltan acuerdo con
Fernando y formalización de la regla. El diseño de biblioteca siguiente queda
como propuesta anterior sin autorización de ejecución. Los pasos independientes
ya aprobados no requieren mover el núcleo para continuar.

- Ficheros propuestos: `libs/urban-data/pom.xml`, `libs/urban-data/src/main/java/`
  con las cuatro clases puras de `shared.geo` y núcleo del parser municipal;
  sus tests. Mantener nombres públicos geo; `package-info` Modulith sigue en
  monolito. `GeoJsonCatalogParser` actual queda adaptador Spring con firma y
  enum UrbanSource compatibles. La biblioteca no importa Spring/JPA ni el
  enum del monolito; recibe formato/tipo puro.
- Cambios declarados para Nacho/Fernando: dependencia local en `pom.xml` raíz
  y `services/external-data/pom.xml`; build previo en Dockerfile raíz y externo,
  contexto selectivo de Compose y jobs consumidores de `.github/workflows/ci.yml`,
  `performance-smoke` y build Java de CodeQL si lo precisa. No convertir raíz
  en agregador ni mover backend. Documentar primer install en `docs/development.md`.
- Tests CA1: `GeoPointTest`, `GeoDistanceTest`, `GeoTerritoryTest`,
  parser core y `GeoJsonCatalogParserTest` del adaptador.
  Fixtures existentes (incluido EMT), mismos resultados antes/después.
- Verificar: `./mvnw -f libs/urban-data/pom.xml -B install`, después
  `./mvnw -B -Dtest=GeoJsonCatalogParserTest,ModularityTests test` y compilación
  del servicio. Comprobar clon sin artefacto previo en CI/Docker; el install
  es prerrequisito explícito, no una dependencia disponible en Maven Central.
- [ ] Hecho. Detenerse si el empaquetado acordado resulta distinto.

## 2. Modelo y migraciones de la BD externa

- Ficheros: nuevas migraciones `services/external-data/src/main/resources/db/migration/`
  con timestamp libre; paquetes propios `catalog`, `weather`, `refresh`.
  Catálogo/versiones activas/estado, observaciones y presupuesto/pausas/exclusión.
  Sin migraciones del monolito ni edición de migraciones integradas.
- Tests CA4/5: `CatalogPersistenceIntegrationTest`,
  `WeatherPersistenceIntegrationTest`, `RefreshStateIntegrationTest` con
  PostgreSQL 16: rollback, unicidad, corrección, repetición y dos propietarios.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=CatalogPersistenceIntegrationTest,WeatherPersistenceIntegrationTest,RefreshStateIntegrationTest test`.
- [x] Hecho: migración nueva `V202612281500__external_data_persistence.sql`,
  `ExternalSource`, `catalog/CatalogStore`, `weather/WeatherStore` y
  `refresh/RefreshStateStore`, exclusivamente en services/external-data.
  Las tablas son catalog_sources/catalog_versions/catalog_entries,
  weather_observations, refresh_states y provider_call_reservations.
  Índices únicamente de PK/unicidad necesarios para identidad/integridad.
- Evidencia: test inicial de esquema rojo (catalog_sources inexistente);
  test del intervalo de lluvia rojo ante NULL, corregido con CHECK IS TRUE;
  suite completa del servicio: **24 tests, 0 fallos/errores/skips**, BUILD SUCCESS.
  Integración PostgreSQL: rollback de copia parcial, hash repetido/corrección,
  ausencia vs cero, dos propietarios, publicación concurrente y presupuesto
  de última hora (6), pausa persistida y otra instancia sobre la misma base.
  No equivale a reiniciar un proceso completo ni a probar descargas/scheduler.
- Se preserva ingestedAt/procedencia; un import antiguo no mueve el puntero
  activo hacia atrás. La reserva se confirma en una transacción corta, antes
  del futuro HTTP, y no contiene claves/URLs. El refresco real/reintentos/purga
  y la comprobación de propiedad de la tarea durante la orquestación se cierran
  en pasos 3/6, no por crear estas tablas.

## 3. Importación municipal con publicación atómica

- Descarga independiente implementada: `providers/municipal/MunicipalDownloadClient`,
  solo URLs fijas verificadas, límite16MiB, tiempos finitos y redirects desactivados.
  SSL bundle municipal con copia exacta del certificado público FNMT existente;
  no se desactiva TLS/hostname. Sin bean ni descarga automática. Las pruebas HTTP
  simuladas conservan bytes EMT y rechazan vacío/exceso/no200; la carga del bundle
  se comprueba sin red. La normalización/publicación completa sigue pendiente del
  paso1, sin reimplementar parsers ni presentar el downloader como importación.

- Ficheros: adaptadores propios `catalog`/`providers/municipal`; reutilizar
  TLS FNMT, URLs/fixtures verificadas y núcleo del paso 1. Lectura HTTP fuera
  de transacción; validación completa antes de activar versión.
- Tests CA1/4/5: `MunicipalImportIntegrationTest`, fuentes vacías/incompletas,
  fallo a mitad, misma huella, EMT deduplicada y exclusión tras reinicio.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=MunicipalImportIntegrationTest test`.
- [ ] Hecho.

## 4. Normalización meteorológica y elegibilidad

- Incremento independiente implementado: `weather/AemetObservationParser`
  valida metadatos/unidades y normaliza la muestra real, preservando opcionales,
  intervalo, offset y huellas. Filas inválidas se cuentan sin perder las válidas;
  un lote sin filas válidas falla. `WeatherObservationAge` cubre únicamente edad
  inclusiva y futuro respecto a reportedAt; no implementa distancia/selección.
  Las fixtures son copias byte a byte de samples/, con atribución en su README.
  El contrato de metadatos se valida de forma conservadora contra las unidades
  documentadas; cambios de descripción/unidad no reconocidos requieren revisión.

- Ficheros: `weather/AemetObservationParser`, DTO/value objects y selector
  puro con Clock; tests/fixtures copiadas de las muestras saneadas sin alterar
  los originales ni duplicar lógica geo. Copiar fixtures de datos es válido;
  copiar algoritmos geo/parser para mantener dos versiones no.
- Tests CA2/3: `AemetObservationParserTest`, `WeatherEligibilityTest`: unidades,
  opcionales/cero, offset, intervalos, futuro, frontera 6 h/25 km y justo fuera,
  estación próxima inválida frente a otra elegible, desempate y ausencia.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=AemetObservationParserTest,WeatherEligibilityTest test`.
- [ ] Hecho.

## 5. Cliente AEMET restringido

- Transporte independiente implementado: `providers/aemet/AemetClient`, sin
  bean, scheduler ni invocación al arrancar. RestClient/JDK ya disponibles,
  TLS normal, sin redirects y destinos https://opendata.aemet.es:443 sin
  userinfo/fragmento. Reserva antes de cada HTTP mediante frontera inyectada;
  el futuro orquestador la conectará al presupuesto persistido. No se afirma
  todavía ese cableado ni la política completa de Resilience4j.
- Clave solo en operación; cuerpos limitados, sin guardar URLs temporales;
  errores sin URL/cuerpo/causa sensible. TLS, validación, presupuesto y 4xx no
  son transitorios; transporte/5xx pueden serlo. HTTP y sobre se validan por
  separado. No hay reintento automático oculto ni clave real en los tests.

- Ficheros: `providers/aemet` y configuración propia. Patrón HTTP/TLS y
  Resilience4j aprobado; sin SDK/dependencia nueva ni modificar deliver común.
- Tests CA4/6: `AemetClientTest`: HTTP y estado del sobre, dos pasos, caducidad,
  autenticación frente a descarga, cuerpos/tipos inválidos, TLS/destino,
  redirects/userinfo, no clave en segunda petición/logs. Respuestas sintéticas
  de errores identificadas como tales; no fingir sobre real 6172X.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=AemetClientTest test`.
- [ ] Hecho.

## 6. Presupuesto, refresco, retención y concurrencia

- Ciclo explícito implementado en `refresh/AemetRefreshCoordinator`: conecta
  las reservas persistidas, el cliente restringido, metadatos/normalización,
  publicación y purga en una transacción final. La tanda configurada se publica
  solo si todas sus descargas/validaciones han terminado y conserva la copia
  anterior ante un fallo; no hace selección por distancia ni emite contexto.
  Cada HTTP comprueba también propietario vigente antes de gastar presupuesto.
  HTTP queda fuera de las transacciones; no se añade bean/scheduler ni se activa
  AEMET. El ciclo realiza un intento; el retry/circuito común sigue pendiente.
- `AemetRefreshIntegrationTest`:10tests correctos con PostgreSQL16/HTTP simulado,
  reloj controlado y nuevas instancias. Cadencia/presupuesto persistidos,
  429 y recuperación al vencer la pausa, 401 sin bucle, reserva abandonada,
  caducidad entre llamadas y antes de publicar, descarga/metadatos incompletos
  y rollback de escrituras parciales ante fallo SQL. No equivale a matar y
  reiniciar una JVM ni a consumir cuota real.
- Antes de cablear retry/circuito: el POM externo todavía no incluye
  Resilience4j aunque el monolito usa2.4.0. El paso5 dice «sin dependencia nueva».
  Se propone aclarar y aprobar en este plan la incorporación acotada de
  `resilience4j-circuitbreaker` y `resilience4j-retry`2.4.0 en el POM propio,
  reutilizando ADR-0025. No se añade esa dependencia ni se crea un circuito
  artesanal mientras esta discrepancia del plan no esté resuelta.

- Primitivas independientes añadidas: `RefreshPolicy` interpreta Retry-After
  (segundos/fecha HTTP, fallback próximo ciclo al menos1h) y limita un retry
  transitorio; `RefreshStateStore.publishIfOwned` impide publicar desde una
  tarea cuya reserva expiró o cambió de propietario, con bloqueo transaccional
  corto exclusivamente para escrituras. `WeatherStore.purgeBefore` conserva
  el límite inclusivo de retención sin tocar fotos/recibos. No son un scheduler
  activo ni acreditan recuperación completa de JVM/HTTP; siguen pendientes
  el cableado, configuración, reintento/circuito y los tests extremo a extremo.

- Ficheros: orquestadores `refresh`, repositorios/servicios propios,
  programación/configuración `application.yml`; Clock inyectado. Reserva de
  llamadas persistida antes de HTTP y exclusión con vencimiento recuperable;
  no conexión JDBC retenida durante la llamada. Integrar circuito/retry ya
  disponibles; cada intento consume el presupuesto global, no uno por capa.
- Tests CA4/5/6/7: `RefreshPolicyTest`, `AemetRefreshIntegrationTest`,
  `RetentionIntegrationTest`: 6 llamadas/h entre tareas y reinicios, 429 con
  fecha/segundos/ausente, pausa persistida, no bucle 401, máximo un retry,
  reloj avanzado, purga 7 d y copia municipal/meteorológica independiente.
  Recibos/fotos de 014 no existen aquí; no crear FK que obligue a borrarlos.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=RefreshPolicyTest,AemetRefreshIntegrationTest,RetentionIntegrationTest test`.
- [ ] Hecho.

## 7. Operación, contrato y verificación final

- Ficheros: health/métricas propios, tests de logs/configuración,
  `services/external-data/README.md`, `.env.example`, Compose solo variables
  consumidas por el servicio, C4 y ADR-0017. `docs/api/openapi.json` del
  monolito no debe variar; externo sin rutas de negocio en este incremento.
- Tests CA7/8: `ProviderHealthTest`, `ExternalDataConfigurationTest`,
  `ExternalDataLoggingTest`, regresiones existentes del servicio y del monolito.
- Verificar biblioteca install; `./mvnw -f services/external-data/pom.xml -B verify`;
  `./mvnw -B verify`; `docker compose --profile app config --quiet`;
  build Docker ambos consumidores; comprobación C4/OpenAPI y diff/status.
  No usar clave/proveedores en CI. Validación real controlada posterior con
  clave del responsable, destino/quota confirmados y hashes sin secretos.
- [ ] Hecho.

## Correspondencia y límites de revisión

| CA | Pruebas que lo acreditan |
|---|---|
| 1 | Paso 1 + MunicipalImportIntegrationTest |
| 2 | AemetObservationParserTest |
| 3 | WeatherEligibilityTest |
| 4 | Persistencia + MunicipalImportIntegrationTest + AemetRefreshIntegrationTest |
| 5 | RefreshStateIntegrationTest + AemetRefreshIntegrationTest |
| 6 | AemetClientTest + RefreshPolicyTest + AemetRefreshIntegrationTest |
| 7 | RetentionIntegrationTest + ProviderHealthTest |
| 8 | ExternalDataConfigurationTest + ExternalDataLoggingTest |

Los nombres nuevos son propuestos, no tests ya ejecutados. Al implementar,
registrar comandos/salida reales; no marcar CA por preparar esta tabla.

### Verificación del incremento independiente · 28/12/2026

- Suite completa actual del servicio: **68 tests, 0 fallos/errores/skips**,
  `./mvnw -f services/external-data/pom.xml -B verify`, BUILD SUCCESS.
- Incluye 9 de normalización AEMET,3 de edad,12 de cliente AEMET,4 de descarga
  municipal y1 de SSL bundle,3 de política,10 del ciclo/recuperación y regresiones
  PostgreSQL/operación.
  Cuatro comprobaciones Node de Compose/wrapper correctas.
- TDD: compilación roja por ausencia inicial de parser/clientes, después verde.
  Sin clave real ni solicitudes de red a proveedores. Fixtures y certificado
  copiados byte a byte; huellas comparadas con originales versionados.
- No se modifican fuentes/pom/OpenAPI del monolito ni se repiten sus2986tests
  anteriores sin cambios. No se declaran completos CA1/3/5/6/7/8: faltan el
  núcleo geo/parser, la orquestación programada/configuración, resiliencia y métricas
  de negocio, así como pruebas de recuperación completa y validación real.

P5 toca geo/parser propios y servicio nuevo. Cambios de build compartidos
requieren revisión de Nacho/Fernando. No tocar identity/incidents/lifecycle/search,
frontend, audit, run.sh/kit congelado, esquemas ajenos, RF04 ni recepción 014.
Sin índices especulativos, PostGIS, caché o nuevo broker. Migraciones/constraints
mínimas del modelo propio sí forman parte de esta propuesta.

## ¿Qué haría fallar esto?

- Cuota real inferior al presupuesto local: bajar configuración/pausar antes
  de activar, sin afirmar autorización del proveedor por esta cifra.
- Destino de descarga real distinto: denegar y verificarlo, sin allow-all.
- Lote inválido o caída: conservar versión anterior sin fingir frescura.
- Memoria/HTTP/JDBC retenidos durante refresco: límites y prueba concurrente.
- Build limpio no resuelve biblioteca: comprobar paso previo en TODOS los
  consumidores antes de integrar, sin depender del repositorio Maven local.
