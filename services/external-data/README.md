# Servicio de datos externos · ingesta y contexto durable

## Resolución remota (014)

Spec/plan aprobados por Fernando, Nacho y Javier el30/12; ADR-0017 aceptado y
ADR-0034 amplía0006 sin reescribirlo. El POST interno de resolución conserva
eventId/huella/respuesta en la misma transacción;201nuevo/200repetido,409conflicto,
422entrada/versión,503sin primera copia municipal. Clave X-Service-Key y cuerpos
≤256KiB, sin descargas dentro de la resolución. `/internal/v1/districts` ofrece
páginas1–100 ligadas a una versión, conservada entre páginas tras otro refresco.

El monolito usa deliverAndRead y confirma la foto antes de completar la publicación.
Una respuesta entregada pero inválida deja ausencia, log saneado y métrica, sin
reintentar infinitamente. Las fotos y selecciones permanecen locales, con referencia
al reporte original tras split. Weather es opcional, con estación/fecha/unidades/
atribución AEMET; ausencia no significa cero. No hay relleno retrospectivo.

Compose remoto por defecto; aplicación local por defecto. Conectar clave interna
privada en ambos servicios, URL interna y activar proveedores conscientemente:
[despliegue](../../docs/deployment.md) y [validación](../../docs/specs/urbancontext/014-entrega-contexto/validacion-despliegue.md).
Edad6h/distancia25000m/refrescoPT1H son configurables; distancia en
`EXTERNAL_DATA_AEMET_MAX_DISTANCE_METERS`, radio de candidatos en
`EXTERNAL_DATA_CONTEXT_RADIUS_METERS` (100m por defecto).

## Refresco programado (013, paso 7)

El proceso registra un scheduler de un hilo: primer tick tras1s y después60s
desde que termina el anterior. No descarga cada minuto: los coordinadores
consultan cadencia, pausa y reserva duraderas antes de HTTP. MunicipioPT24H,
AEMETPT1H; tras fallo de descarga/normalización municipal se reintenta a15min,
conservando PT24H tras éxito.
Una fuente que falla no impide comprobar las restantes. No retiene
JDBC durante HTTP. Otra instancia usa las mismas reservas con vencimiento5min.

Ambos proveedores están **desactivados por defecto**, también en tests/CI:
`EXTERNAL_DATA_URBAN_ENABLED=false`, `EXTERNAL_DATA_AEMET_ENABLED=false`.
Activar en el entorno de etapa4 tras revisión/aceptación correspondiente;
no introducir claves en argumentos, Git, logs ni capturas. La clave AEMET
se inyecta por `AEMET_API_KEY`; el objeto de configuración redacta su valor.
Compose solo añade variables a este servicio: no cambia monolito ni bases ajenas.
El entorno congelado de Exp2 no usa este Compose.

La tabla de variables y unidades está en la spec013. Configuración inicial:
una estación verificada6175X,6llamadas/h globales y un retry transitorio;
hay margen sobre las3llamadas ordinarias. Añadir una segunda estación con
el mismo presupuesto deja sin margen el ciclo: revisarlo antes de hacerlo.
La configuración rechaza clave ausente al activar, estaciones/budget inválidos,
duraciones no positivas y retención inferior a edad máxima.

`external_data.refresh` exporta duración y contador por `source`/`outcome`
(cuatro fuentes y resultados cerrados); `external_data.weather.rejected_rows`
cuenta filas rechazadas. Fallos inesperados quedan como FAILED y se conserva
la copia anterior; logs ECS solo añaden fuente/resultado, sin causa/URL/cuerpo.

`external_data.source.last_check_timestamp_seconds` y
`external_data.source.last_success_timestamp_seconds` distinguen intento real
y éxito por las cuatro fuentes fijas: SKIPPED no mueve ninguno; un fallo mueve
solo la comprobación. Son métricas del proceso y arrancan en NaN, no fechas
duraderas ni prueba de que haya llegado a ejecutarse HTTP. ProviderHealth
consulta las fechas persistidas tras reiniciar.

[Validación real y recuperación aislada](../../docs/specs/urbancontext/013-fuentes-y-refresco/validacion-real-y-recuperacion.md):
overlay propio, sin puertos al host ni volúmenes del experimento. Las pruebas
con proveedores activos siguen sujetas a aprobación; la guía no es evidencia
de ejecución ni habilita014.
Liveness/readiness siguen midiendo proceso/base, no hacen HTTP al proveedor.
Estas métricas no certifican frescura. El indicador `providers` consulta solo
las fechas persistidas: municipio≤48h y observación AEMET≤6h, nunca futuras.
Con proveedores activos y datos ausentes/caducados o error de lectura devuelve
UNKNOWN, sin causa sensible ni llamadas externas; readiness/liveness no incluyen
este indicador. UP con ambos interruptores apagados solo acredita desactivación,
no disponibilidad de contexto. La validación real sigue pendiente.

La programación013 no ejecuta HTTP en el alta;014 proporciona la resolución interna.
Las secciones siguientes describen la evolución de los componentes; donde
indican «sin scheduler» corresponde al incremento explícito anterior.

[Comprobación real de cabeceras/codificación AEMET en PowerShell5.1](../../docs/specs/urbancontext/013-fuentes-y-refresco/comprobar-cabeceras-aemet-windows.md):
clave por diálogo protegido,3solicitudes como máximo, sin guardar/imprimir
clave, sobre ni URLs temporales. Ejecutada por Juanjo30/12: datos text/plain
ISO-8859-15, operación/metadatos JSON UTF8. Evidencia y hashes en013/samples/
aemet-cabeceras-20261230.md. Se admite solo esa excepción de datos con decoder
estricto y regresiones noASCII; bytes/hash originales preservados. No activa014.

Spec/plan [urbancontext/012](../../docs/specs/urbancontext/012-base-servicio-datos-externos/spec.md),
issue #243, ADR-0022 y ADR-0027. Java 17, Spring Boot 4.0.5 y PostgreSQL 16,
con datasource y Flyway propios. No importa clases ni consulta bases del monolito
o auditoría. Reutiliza el patrón del servicio de auditoría integrado en #387.

**Implementado:** base operativa, persistencia, copia geo/parser equivalente,
ciclos explícitos de importación municipal/AEMET, selección meteorológica y
resiliencia de 013, con pruebas simuladas. **No activado:** refresco periódico
y proveedores reales. No recibe eventos ni resuelve contextos remotos. No tiene
rutas de negocio, usuarios ni API pública; el contexto actual sigue en el monolito.
No se declara completado el microservicio obligatorio por arrancar este proceso.

## Variables

| Variable | Uso |
|---|---|
| EXTERNAL_DATA_DB_URL | JDBC de su propia base; obligatorio fuera de Compose |
| EXTERNAL_DATA_DB_USER | Usuario de su propia base |
| EXTERNAL_DATA_DB_PASSWORD | Contraseña privada de su propia base |
| MANAGEMENT_PORT | Gestión interna; 8081 por defecto |
| LOGGING_STRUCTURED_FORMAT_CONSOLE | `ecs` por defecto; texto vacío para desarrollo si se necesita |

Compose fija la URL a `external-data-db:5432/external_data` y admite usuario y
contraseña externos. Sus valores por defecto son únicamente para local; usar
credenciales privadas en despliegue. No compartir la contraseña de audit/monolito.
No añadir clave AEMET, JWT o clave de servicio hasta implementar su consumidor.

## Pruebas y OpenAPI

Con Docker disponible, desde esta carpeta:

```bash
./mvnw -B verify
./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test
```

En Windows, sustituir `./mvnw` por `mvnw.cmd`. Los tests arrancan PostgreSQL 16
efímero con Testcontainers; no usan la base local. La prueba de caída detiene
**su contenedor de test**, no el del usuario. No necesita claves ni proveedores.

La instantánea propia está en `docs/openapi.json`, sin endpoints de negocio.
Su prueba exige que siga vacía y compara el contrato completo. No regenerar el
OpenAPI del monolito por este servicio. La migración propia V202612281500 crea el modelo aprobado de 013;
no copiar migraciones ni tablas de otros servicios.

Desde la raíz, `node --test services/external-data/compose.test.mjs` comprueba
dependencia exclusiva, volúmenes separados, perfil y ausencia de puertos al host.
El job de CI `external-data-service` ejecuta la suite cuando cambia este servicio,
su configuración compartida o el workflow; evita ejecutar la suite si no afecta.

## Arranque aislado de desarrollo

Desde la raíz y con las credenciales privadas de la base en `.env` o el entorno:

```bash
docker compose --profile app up -d --build --wait external-data-service
docker compose ps external-data-db external-data-service
docker compose exec -T external-data-service curl -fs http://localhost:8081/actuator/health/readiness
docker compose exec -T external-data-service curl -fs http://localhost:8081/actuator/prometheus
```

Solo arranca el servicio y su base; no espera a monolito, audit ni frontend.
Evitar arrancar otro stack que use los mismos nombres de contenedor. No ejecutar
`down -v` para probarlo ni reutilizar volúmenes de mediciones congeladas.
La API 8080 y gestión 8081 permanecen en la red Docker, sin puerto al host.
Para el contrato: `docker compose exec -T external-data-service curl -fs http://localhost:8080/v3/api-docs`.

Con `--profile observability`, Prometheus descubre el nombre DNS del servicio
y consulta su gestión; no se publica el puerto. Si no está arrancado, ese nombre
no aporta un destino de scrape. No se hace que Prometheus dependa de este proceso
para arrancar, ni se cambian los destinos ya existentes.

## Salud, métricas y logs

- `health` y `readiness` incluyen la conexión a su PostgreSQL; responden 503 si
  falla. `liveness` no depende de la base ni de proveedores externos.
- Solo se exponen `health` y `prometheus`, nunca `env`, `heapdump` o credenciales.
- Métricas JVM, HTTP y pool; histogramas de HTTP y adquisición de conexiones.
  Las rutas desconocidas no generan una etiqueta distinta por id.
- Logs JSON ECS, nombre `external-data-service`; filtro X-Request-ID con la
  validación y limpieza MDC del patrón existente. No se registran secretos.

Para #389, esta base permite medir el coste del proceso y su base; **no** permite
presentar como medida de F4 una ejecución sin ingesta ni entregas activas. La
campaña Exp2 se mantiene en su referencia congelada (pilotosv0.2.0; oficial
v0.2.1/9934ae72 publicada) y no usa este Compose de etapa4.

## Siguientes incrementos

013 está aprobada por Fernando. Nacho/Fernando aceptan copia geo/parser por
proceso, verificada con los mismos fixtures/tests; no hay biblioteca ni cambio
del build del equipo. 014 aprobada y desarrollada en su rama propia:
[013 · Fuentes/AEMET/refresco](../../docs/specs/urbancontext/013-fuentes-y-refresco/spec.md)
y [014 · Entrega/identidad/distritos](../../docs/specs/urbancontext/014-entrega-contexto/spec.md).
Las muestras AEMET se sanean antes de versionarlas; nunca incluir la clave.

## Persistencia de 013, paso 2

- Catálogos: versiones por fuente/huella, entradas normalizadas con geometría
  JSON WGS84 y puntero activo. Publicar una copia es transaccional; un lote
  inválido conserva la anterior y una huella repetida no duplica versiones.
  El parser propio del proceso valida geometría con el mismo núcleo aprobado
  del monolito. La base comprueba además estructura mínima.
- Observaciones: identidad estación/instante, coordenadas, unidades, intervalo
  de lluvia, hashes de datos/metadatos e ingesta. Opcionales nulos y cero son
  distintos; corregir la copia importada no crea ni sobrescribe fotos de 014.
- Refresco: exclusión con propietario/caducidad, pausa persistida y reservas
  del presupuesto de la última hora, serializadas por fuente. Para AEMET hay
  una fuente lógica global, sin guardar la clave. Son primitivas de persistencia,
  **no** un scheduler/cliente HTTP operativo. No se consumen nuevas variables.

Tests: PersistenceSchemaIntegrationTest, CatalogPersistenceIntegrationTest,
WeatherPersistenceIntegrationTest y RefreshStateIntegrationTest, con PostgreSQL16.
No se han añadido rutas, tablas ajenas ni índices de rendimiento. Las únicas
dependencias nuevas propias son Resilience4j retry/circuitbreaker2.4.0, aprobadas
por Fernando en #402 y ya aceptadas por ADR-0025.
Muestras AEMET originales, OpenAPI y geometría del monolito permanecen intactos.

## Normalización y transporte AEMET preparados (013)

`AemetObservationParser` valida el JSON y los metadatos del producto convencional
verificado. Conserva estación, coordenadas, fechas UTC, opcionales, unidades,
intervalo de lluvia y hashes; un dato ausente no se convierte en cero. Unidades
o descripciones no reconocidas fallan de forma conservadora. Las fixtures de
tests son copias exactas de las [muestras y atribución AEMET](../../docs/specs/urbancontext/013-fuentes-y-refresco/samples/README.md).
`WeatherEligibility` selecciona la estación más cercana entre las elegibles,
con edad/distancia inclusivas6h/25km, última observación por estación y
desempate estable. `WeatherObservationAge` conserva el componente temporal.

`AemetClient` realiza operación autenticada y descargas restringidas, con TLS,
sin redirecciones, límites de cuerpo y tiempos finitos. Reserva cada llamada
mediante una función inyectada; no conserva URLs ni propaga la clave a descargas.
No está registrado como bean ni se invoca desde el arranque. No hay nuevas
variables consumidas ni llamadas reales. El presupuesto está conectado al ciclo; withResilience incorpora explícitamente
retry0–1 y circuito compartido, sin duplicar intentos en el coordinador. La
programación/configuración final siguen pendientes; la activación requiere
aceptación formal restante del ADR-0017 y comprobación real controlada.

`RefreshPolicy` prepara pausas y límite de reintento sin dormir ni crear hilos.
La publicación comprueba la propiedad vigente de la reserva dentro de una
transacción corta; una tarea expirada no puede publicar tras su sucesora.
La purga de observaciones es idempotente y no alcanza fotos/recibos históricos.
Son componentes probados, no una ingesta completa ya operativa.

## Descarga municipal preparada (013)

`MunicipalDownloadClient` conserva las tres URLs oficiales existentes, acepta
solo esas fuentes y limita cada recurso a16MiB. Usa el SSL bundle `municipal`
con copia exacta del certificado público FNMT ya versionado en el monolito,
con validación TLS y de hostname y sin seguir redirecciones. No está registrado
como bean ni descarga al arrancar. MunicipalRefreshCoordinator conecta el parser con publicación atómica,
cadencia persistida y reserva por fuente. Normaliza barrios/distritos y EMT
con los campos verificados. No se acredita validación de red real por probar
HTTP simulado ni se activa una tarea al arrancar.

## Ciclo AEMET explícito y recuperación (013)

`AemetRefreshCoordinator` conecta las primitivas ya implementadas sin registrarse
como bean ni programar tareas. Recibe Clock, configuración y fábrica del cliente;
no conserva la clave. Solo una tarea con reserva vigente puede gastar llamadas y
publicar. HTTP se ejecuta fuera de transacciones. La tanda de estaciones se
normaliza antes de publicar; publicación, purga y próxima fecha se confirman
juntas. Una descarga/metadatos inválidos o fallo de BD conservan la copia anterior.

Cadencia, presupuesto y pausas429 están en PostgreSQL y sobreviven a nuevas
instancias del coordinador. Una reserva abandonada permite recuperar el trabajo
al caducar; la tarea antigua no puede seguir descargando ni publicar después.
Los tests prueban estas condiciones sin llamadas reales ni reinicio completo de
JVM. La fábrica puede aplicar withResilience con un circuito compartido entre
ciclos. Solo se reintentan fallos transitorios, como máximo una vez por HTTP;
cada intento consume presupuesto. Metadatos≤256KiB, mínimo3llamadas por estación
y purga de reservas fuera de la ventana1h están verificados.
La programación/configuración final y la activación del proveedor siguen pendientes;
no hay que introducir una clave ni ejecutar una importación manual por este cambio.
