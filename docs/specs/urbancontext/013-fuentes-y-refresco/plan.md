# Plan propuesto · 013 · Fuentes y refresco

Spec: [spec.md](spec.md). Refs #243. Aprobado por Fernando en
[#402](https://github.com/josejavigb/urbanpulse-/pull/402#pullrequestreview-6528910636)
el 28/12/2026, con autorización explícita de comenzar por **paso 2** si sigue
pendiente la conformidad de Nacho a la biblioteca. El28/12 Fernando acepta
la alternativa por proceso y las dependencias Resilience4j (enlace debajo); ADR-0017 no se marca accepted con una sola aprobación. No se
activa ningún proveedor ni se implementan contratos de 014 por esta excepción.

## 1. Núcleo geo/parser por proceso · alternativa aprobada

Nacho rechaza libs/urban-data en [su revisión](https://github.com/josejavigb/urbanpulse-/pull/402#pullrequestreview-6531910680).
Fernando acepta expresamente copia por proceso y Resilience4j2.4.0 en
[su respuesta](https://github.com/josejavigb/urbanpulse-/pull/402#issuecomment-8155710234).
Se aplica esa autorización, no se crea biblioteca ni se cambia el build del equipo.
Nacho pide formalizar ADR-0006/AGENTS.md en su aprobación de#402 y Juanjo
autoriza atenderlo: modificación textual acotada a una implementación por
proceso, con los mismos fixtures/casos/valores. No cambia el algoritmo ni otro
módulo; se solicita revisión a Nacho. GeoDistanceTest/GeoTerritoryTest son
idénticos tras adaptar solo paquete/imports, comprobado mecánicamente.

- Ficheros propios: geo/GeoPoint,GeoDistance,GeoBoundingBox,GeoPolygon;
  catalog/GeoJsonCatalogParser y UrbanSource. Copia mecánica del monolito con
  paquetes propios y sin @Component en el parser; no se cambia algoritmo.
- Los mismos tests/fixtures puros: GeoPointTest,GeoDistanceTest,GeoTerritoryTest,
  GeoJsonCatalogParserTest,MunicipalGeoJsonValidationTest y dos casos EMT de
  MunicipalFormatRegressionTest; CatalogFixtures conserva literalmente los
  puntos/áreas sintéticos del test de integración original. El caso del
  importador Spring antiguo no se copia: el nuevo ciclo tiene pruebas propias.
- [x] Implementado: **69tests puros correctos**, sin dependencia al monolito,
  install local, cambio de Docker/CI/Compose ni modificación de su API.
- Comando: `./mvnw -f services/external-data/pom.xml -B -Dtest=GeoPointTest,GeoDistanceTest,GeoTerritoryTest,GeoJsonCatalogParserTest,MunicipalGeoJsonValidationTest,MunicipalFormatRegressionTest test`.
- Mantener equivalencia al evolucionar cada copia; no mantener algoritmos
  distintos bajo el mismo contrato. La actualización común de reglas la coordina Nacho.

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
  se comprueba sin red. MunicipalRefreshCoordinator ya conecta el parser aprobado con publicación
  atómica/cadencia/reserva y campos ID_BARRIO/NOMBARRIO, ID_DISMUNI/NOMBRE
  y EMT. Cuatro tests de integración correctos: fuentes independientes, hash
  repetido, copia inválida y reserva expirada; no se afirma descarga real.

- Ficheros: adaptadores propios `catalog`/`providers/municipal`; reutilizar
  TLS FNMT, URLs/fixtures verificadas y núcleo del paso 1. Lectura HTTP fuera
  de transacción; validación completa antes de activar versión.
- Tests CA1/4/5: `MunicipalImportIntegrationTest`, fuentes vacías/incompletas,
  fallo a mitad, misma huella, EMT deduplicada y exclusión tras reinicio.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=MunicipalImportIntegrationTest test`.
- [x] Código del ciclo explícito verificado con HTTP simulado. Validación real pendiente del paso7.

## 4. Normalización meteorológica y elegibilidad

- Incremento independiente implementado: `weather/AemetObservationParser`
  valida metadatos/unidades y normaliza la muestra real, preservando opcionales,
  intervalo, offset y huellas. Filas inválidas se cuentan sin perder las válidas;
  un lote sin filas válidas falla. `WeatherObservationAge` cubre únicamente edad
  inclusiva y futuro respecto a reportedAt; se conserva como componente temporal reusable; la selección está en WeatherEligibility.
  Las fixtures son copias byte a byte de samples/, con atribución en su README.
  WeatherEligibility añade selección por estación más cercana elegible con
  límites inclusivos de6h/25km, última observación por estación y desempate
  estable; cinco tests correctos. El contrato de metadatos se valida de forma conservadora contra las unidades
  documentadas; cambios de descripción/unidad no reconocidos requieren revisión.

- Ficheros: `weather/AemetObservationParser`, DTO/value objects y selector
  puro con Clock; tests/fixtures copiadas de las muestras saneadas sin alterar
  los originales ni duplicar lógica geo. Copiar fixtures de datos es válido;
  las copias geo/parser equivalentes por proceso están aprobadas; no mantener variantes divergentes.
- Tests CA2/3: `AemetObservationParserTest`, `WeatherEligibilityTest`: unidades,
  opcionales/cero, offset, intervalos, futuro, frontera 6 h/25 km y justo fuera,
  estación próxima inválida frente a otra elegible, desempate y ausencia.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=AemetObservationParserTest,WeatherEligibilityTest test`.
- [x] Normalización y selección verificadas, sin activar proveedor.

## 5. Cliente AEMET restringido

- Transporte independiente implementado: `providers/aemet/AemetClient`, sin
  bean, scheduler ni invocación al arrancar. RestClient/JDK ya disponibles,
  TLS normal, sin redirects y destinos https://opendata.aemet.es:443 sin
  userinfo/fragmento. Reserva antes de cada HTTP mediante frontera inyectada;
  AemetRefreshCoordinator la conecta al presupuesto persistido. Resilience4j
  retry/circuito está disponible mediante withResilience, sin activación al
  arrancar ni scheduler. El circuito se comparte entre ciclos desde configuración.
- Clave solo en operación; cuerpos limitados, sin guardar URLs temporales;
  errores sin URL/cuerpo/causa sensible. TLS, validación, presupuesto y 4xx no
  son transitorios; transporte/5xx pueden serlo. HTTP y sobre se validan por
  separado. El retry es explícito y acotado:0–1, espera0–5s, solo fallos transitorios;
  cada intento reserva presupuesto. Circuito abierto no gasta llamadas;
  401/403/429/TLS/presupuesto no se reintentan. No hay clave real en tests.

- Ficheros: `providers/aemet` y configuración propia. Patrón HTTP/TLS y
  Resilience4j2.4.0 propio aprobado; sin SDK adicional ni modificar deliver común.
- Tests CA4/6: `AemetClientTest`: HTTP y estado del sobre, dos pasos, caducidad,
  autenticación frente a descarga, cuerpos/tipos inválidos, TLS/destino,
  redirects/userinfo, no clave en segunda petición/logs. Respuestas sintéticas
  de errores identificadas como tales; no fingir sobre real 6172X.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=AemetClientTest test`.
- [x] Transporte y política explícita verificados con HTTP simulado.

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
- Dependencias propias resilience4j-circuitbreaker/retry2.4.0 aprobadas por
  Fernando e incorporadas al POM externo, misma versión de ADR-0025/monolito.
  Un test de integración recupera metadatos503 con4reservas persistidas;
  unitarios prueban máximo un retry, no retry4xx y circuito abierto sin HTTP.
- Correcciones de revisión: presupuesto mínimo3por estación ANTES de reserva/
  HTTP, metadatos256KiB conforme a spec en transporte/parser y purga oportunista
  de reservas al quedar fuera de la ventana1h, sin liberar las activas.
  Los tres defectos se reprodujeron en rojo y se verificaron en verde.

- Primitivas independientes añadidas: `RefreshPolicy` interpreta Retry-After
  (segundos/fecha HTTP, fallback próximo ciclo al menos1h) y limita un retry
  transitorio; `RefreshStateStore.publishIfOwned` impide publicar desde una
  tarea cuya reserva expiró o cambió de propietario, con bloqueo transaccional
  corto exclusivamente para escrituras. `WeatherStore.purgeBefore` conserva
  el límite inclusivo de retención sin tocar fotos/recibos. No son un scheduler
  activo ni acreditan recuperación completa de JVM/HTTP; siguen pendientes
  la programación/configuración final y los tests extremo a extremo de despliegue.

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

30/12, evidencia real de Juanjo recibida: datos text/plain ISO-8859-15; operación
y metadatos JSON UTF8. Corrección restringida por fase/charset, decoder estricto,
bytes/huellas originales conservados hasta el normalizador; pruebas con «Rincón €»
sintético, MIME/fases indebidas,UTF8malformado ynoJSON. Suite completa propia:
**169tests,0fallos/errores/skips**, BUILD SUCCESS. No se repite consulta real.
Logging de fallos inesperados añade solo clase de excepción, sin mensaje/causa;
la prueba de redacción exige IllegalStateException y ausencia del secreto.
ADR0006/AGENTS se alinean con el acuerdo ya revisado por Nacho/Fernando;
GeoDistanceTest y GeoTerritoryTest idénticos tras adaptar paquete/imports.
Docker sigue sin construir en este entorno por descarga de Maven; no se
presenta como prueba desplegada ni se sustituyen imágenes para ocultarlo.

Corrección de revisión de Fernando: plazo municipal tras fallo15min, manteniendo
PT24H tras éxito. MunicipalImportIntegrationTest reproduce en rojo el intento
omitido a900s y verifica en verde899/900s y la cadencia posterior. Suite completa
propia **165tests,0fallos/errores/skips**, BUILD SUCCESS. No cambia el parser ni
se relaja Content-Type/charset de AEMET sin evidencia: instrucciones privadas
de consulta en comprobar-cabeceras-aemet-windows.md, aún no ejecutadas; este
entorno no dispone de PowerShell5.1. Clave y URLs temporales no se publican.

Incremento de operación: métricas por proceso de última comprobación/éxito
con Clock inyectable y cardinalidad fija; UNKNOWN/fechas persistidas de salud
se mantienen independientes del reinicio de métricas. Guía
[validacion-real-y-recuperacion.md](validacion-real-y-recuperacion.md) y overlay
`services/external-data/compose.validation.yml` aíslan nombres/volumen sin puertos,
con test Node de configuración. No activan proveedores ni cierran014. Docker
debe construir con el Dockerfile habitual; no usar una imagen alternativa para
presentar como validado un build que no se pudo completar.

Verificación del incremento: **164tests completos propios correctos**,
BUILD SUCCESS;5tests Node de Compose y5bloques Bash de la guía comprobados
solo sintácticamente. El build Docker de validación falla antes de compilar,
al descargar Maven3.9.11 desde Maven Central con wget. No se altera wrapper/TLS
ni se usa una imagen alternativa: arranque/caída/recuperación del despliegue y
fuentes reales siguen sin ejecutar. La guía permite comprobarlo en el ordenador
del responsable respetando las puertas de activación. CI completa del head
anterior e8de389a verde; la del incremento se comprobará tras publicar.

Incremento29/12: RefreshSettings/RefreshConfiguration/RefreshScheduler conectan
los ciclos existentes. Tick de60s, un hilo, sin HTTP con ambos interruptores
apagados; intervalo real/exclusión/pausa duraderos en PostgreSQL. Circuito
AEMET compartido entre ciclos, reintento acotado y presupuesto global. Una
estación6175X con tope6 deja margen de retry, como pide Fernando. Variables
solo en el servicio propio de Compose y .env.example, sin clave versionada.
Métricas de duración/resultados y filas rechazadas; logs redactados. Pruebas
RefreshSchedulerTest/RefreshSettingsTest cubren desactivación, independencia
de fuentes, tags acotados, binding/rechazo de configuración y no filtrar claves.
ProviderHealth consulta fechas persistidas, sin HTTP ni detalles sensibles:
municipio≤48h y alguna estación configurada observada≤6h, sin fechas futuras.
UNKNOWN ante ausencia/caducidad/error; readiness/liveness siguen proceso/BD.
ProviderHealthTest cubre desactivación, fronteras, futuro y fallo saneado.
Faltan recuperación con proceso desplegado y validación real antes de declarar
CA7/8 completos. No activa014 ni proveedores.

Verificación local29/12: suite completa propia **159tests,0fallos/errores/skips**,
BUILD SUCCESS; tras ajustar el circuito a ADR-0025,7tests específicos de
configuración/scheduler/TLS correctos. Cuatro comprobaciones Node de Compose
y `docker compose --profile app config --quiet` correctos. OpenAPI propio
sin cambios. La CI completa de #370 sobre7840f984 acredita3235tests del
monolito correctos; fuentes/tests/POM/wrapper/contrato comparados e idénticos
al monolito de esta rama. Se detuvo la ejecución local redundante al llegar
esa evidencia; no se presenta como un verify local terminado. #418 ya está
integrada. El servicio propio sí se verifica completo localmente.

Incremento de frescura: suite completa propia **162tests,0fallos/errores/skips**,
BUILD SUCCESS, sin clave ni HTTP real. Se añade después el caso de frontera
meteorológica al test unitario específico; no se presenta esa adición como
una segunda ejecución completa del servicio. OpenAPI propio permanece idéntico.

- Ficheros: health/métricas propios, tests de logs/configuración,
  `services/external-data/README.md`, `.env.example`, Compose solo variables
  consumidas por el servicio, C4 y ADR-0017. `docs/api/openapi.json` del
  monolito no debe variar; externo sin rutas de negocio en este incremento.
- Tests CA7/8: `ProviderHealthTest`, `ExternalDataConfigurationTest`,
  `ExternalDataLoggingTest`, regresiones existentes del servicio y del monolito.
- Sin install de biblioteca; `./mvnw -f services/external-data/pom.xml -B verify`;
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

- Suite completa actual del servicio: **153 tests, 0 fallos/errores/skips**,
  `./mvnw -f services/external-data/pom.xml -B verify`, BUILD SUCCESS.
- Incluye69de equivalencia geo/parser,5de selección meteorológica,4del ciclo
  municipal,17del cliente AEMET y12de su ciclo/recuperación, más regresiones
  PostgreSQL/configuración/operación.
  Cuatro comprobaciones Node de Compose/wrapper correctas.
- TDD: compilación roja por ausencia inicial de parser/clientes, después verde.
  Sin clave real ni solicitudes de red a proveedores. Fixtures y certificado
  copiados byte a byte; huellas comparadas con originales versionados.
- No se modifican fuentes/pom/OpenAPI del monolito ni se repiten sus2986tests
  anteriores sin cambios. No se declaran completos CA1/3/5/6/7/8: faltan el
  orquestación programada/configuración final y métricas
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
- Cada copia geo/parser debe conservar los mismos resultados; no introducir
  dependencia al monolito ni una instalación local que solo exista en un equipo.
