# Plan · 012 · Base independiente del servicio de datos externos

Spec: [spec.md](spec.md). Aprobado expresamente por Fernando y José en #391 el
26/12/2026. Refs #243; no cierra el microservicio obligatorio ni #389.

## Pasos

### 1. Proyecto y base propia

- Ficheros: services/external-data/pom.xml, wrappers/.mvn, Dockerfile,
  ExternalDataApplication.java, application.yml y TestcontainersConfiguration.
  Versiones copiadas del patrón audit vigente; registro Prometheus del patrón
  monolito. No heredar del pom raíz ni importar clases internas del monolito.
- Tests: ExternalDataApplicationTest (CA1), arranque contra PostgreSQL 16 real;
  comprobación de datasource/ausencia de acceso a otras bases.
- Verificar: `cd services/external-data && ./mvnw -B -Dtest=ExternalDataApplicationTest test`.
- [x] Hecho: 1 test de arranque/datasource/Flyway con PostgreSQL 16, sin monolito.

### 2. Operación, contrato y observabilidad

- Ficheros: configuración health/liveness/readiness/Prometheus/ECS,
  web/RequestIdFilter.java con el patrón existente, OpenApiContractTest y
  docs/openapi.json propios. No controlador de contexto ni API de usuario.
- Tests: ExternalDataHealthIntegrationTest (CA2), observación de caída de su DB
  sin depender del proveedor; ManagementEndpointTest (CA4), cabecera requestId,
  métricas y ausencia de etiquetas con datos personales; OpenApiContractTest
  (CA6), instantánea inicial sin rutas de negocio.
- Verificar: `./mvnw -B -Dtest=ExternalDataHealthIntegrationTest,ManagementEndpointTest,OpenApiContractTest test`.
- [x] Hecho: puertos reales, caída de PostgreSQL, liveness y contrato vacío
  comprobados; suite del servicio completa, 9 tests correctos.

### 3. Compose y scrape, con revisión compartida

- Ficheros: docker-compose.yml, .env.example y observability/prometheus/prometheus.yml.
  Solo añadir external-data-db/service, su volumen, configuración propia,
  healthcheck y target interno; no cambiar límites o comportamiento ajenos.
- Prueba: ComposeIdentityTest o comprobación de configuración (CA3/5): nombres,
  volumen/credenciales propios y ningún puerto de gestión publicado. Arranque
  aislado sin monolito/audit; health UP y scrape desde la red de observabilidad.
- Verificar sin publicar secretos: `docker compose --profile app --profile observability config --quiet`;
  `docker compose --profile app up -d --build external-data-service` y prueba
  desde red interna. No usar `down -v` de volúmenes del usuario.
- [x] Hecho: 3 comprobaciones Node de Compose; servicio y DB arrancados solos,
  ambos healthy, ECS válido y destino DNS de Prometheus con up=1.

### 4. CI y documentación de puesta en marcha

- Ficheros: .github/workflows/ci.yml, services/external-data/README.md,
  docs/architecture/workspace.dsl, CHANGELOG Unreleased. Reutilizar filtro por
  rutas de audit-service, sin añadir un workflow paralelo ni tecnología nueva.
- Pruebas: CA7, job ejecutado si cambian servicio/configuración y omitido para
  cambios independientes; no se lanza un workflow manual para demostrarlo.
- README: variables, build/test, arranque aislado, salud/métricas, ningún secreto
  ni ejemplo que parezca completar importación/meteorología todavía ausente.
- C4: actualizar únicamente realidad del proceso/base; flujos de negocio Futuro.
- [x] Hecho: job propio filtrado (8 casos locales de rutas y sintaxis Bash),
  README/C4 actualizados; DSL y configuración/reglas Prometheus validados.

## Verificación final

- [x] `cd services/external-data && ./mvnw -B verify`: 9 tests, 0 fallos/errores,
  BUILD SUCCESS. Instantánea regenerada con el mecanismo del servicio y comparada
  de nuevo sin updateSnapshot en la suite completa.
- [x] CA1 → ExternalDataApplicationTest; CA2 → ExternalDataHealthIntegrationTest;
  CA3/5 → configuración y arranque aislado; CA4 → ManagementEndpointTest;
  CA6 → OpenApiContractTest; CA7 → filtro del job propio (8 casos) y CI.
- Suite raíz obligatoria por los cambios compartidos: resultado en el check
  `build` del commit revisado en #391. No declarar verde por una ejecución de
  la versión anterior; el resultado local completo se registra en la PR.
- [x] Instantánea propia reproducible; OpenAPI general sin modificación.
- [ ] Revisión del código por Fernando/Nacho y José solicitada en #391;
  las aprobaciones previas del 26/12 corresponden a spec/plan, no al código nuevo.
- [x] No clientes, emisores, migración de catálogos ni interfaces nuevas aprobadas
  solo por aparecer mencionadas en DD-002. Spec pasa a implementada al completar
  únicamente esta base, manteniendo #243 abierta para ingestión e integración.

La construcción y prueba de contenedor usan configuración privada de red de
validación (proxy/certificado solo en la etapa de build y exclusión de proxy
para la red Docker interna). No se versiona esa configuración ni se cambia
el Dockerfile del producto para ella; no se desactiva TLS. La imagen se compila
desde fuentes, no copiando un jar de la prueba de Maven. Ningún test usa claves
JWT/AEMET, proveedores reales ni datos de la campaña congelada.

Revisión de José: normalización LF del wrapper añadida a .gitattributes.
Reproducido CRLF con checkout-index/autocrlf=true antes; mismo checkout conserva
LF tras el arreglo. Regresión permanente en compose.test.mjs (4 tests en total)
y filtro CI ampliado para ejecutar el job si cambia .gitattributes.

## Riesgos

- Arrancar con credenciales ajenas → CA1 y revisión de configuración.
- Health depende del proveedor → prueba CA2 con proveedores inexistentes.
- Un puerto de gestión se publica → inspección CA5 y prueba de red Compose.
- Confundir base desplegable con F4 terminado → README/C4/issue separados.
- Esperar #197/AEMET para todo → este plan no consume esos contratos ni datos;
  puede implementarse tras su propia revisión y aprobación.
