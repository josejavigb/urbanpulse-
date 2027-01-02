# Plan aprobado · 014 · Entrega durable e historia del contexto

Spec: [spec.md](spec.md), DD-002v1, #243. **Spec y plan aprobados el 30/12/2026
por Fernando, Nacho y Javier en #402; autoriza build con las condiciones siguientes.** Los acuerdos de Fernando/Nacho/Javier
ya registrados se mantienen; no se reabren. #417 está integrada, se consume
deliverAndRead sin modificar shared.delivery. ADR-0017 aceptado. Orden: pasos 1–3 y weather/panel; IncidentDistrictsChanged;
unión/split; catálogo paginado al final. Puente solo publica, sin consultas.
DTO entregado inválido: no disponible, log saneado y métrica, sin lanzar.
Modo remote en Compose, local en aplicación; conectar las variables existentes
URBANPULSE_DELIVERY_EXTERNAL_DATA_URL y EXTERNAL_DATA_SERVICE_KEY en Compose,
.env.example y docs/deployment.md. Weather opcional/panel aprobados.
Aprobaciones: Fernando issuecomment-8224365485, Nacho pullrequestreview-6562389116
y Javier pullrequestreview-6564041465 de #402.

## 1. Contrato y recibos idempotentes en el servicio externo

- Archivos nuevos propios: resolution/ContextResolutionRequest/Response,
  ResolutionReceiptStore/Service, web/ContextResolutionController y filtro de
  clave interna; migración Flyway nueva de recibo(eventId único,huella,respuesta).
- POST /internal/v1/context-resolutions; EventEnvelope común, sin Long ni
  actor personal. DTO DD-002v1: UUID,versión,punto/instante originales,enrichedAt,
  calidad,territorios,candidatos≤20,fuentes,weather opcional y radio. Reutilizar
  nombres/tipos semánticos del UrbanContextResponse actual para sus componentes,
  añadiendo versión/última comprobación/procedencia/unidades del DD; selección
  permanece local. Límite256KiB, no geometrías completas ni cuerpos de proveedor.
- Transacción única: eventId+huella(type/version/UUID/data)+respuesta. Mismo
  contenido200 reproducible; nuevo201; conflicto409; inválido422; sintaxis400;
  clave401/403. No purgar recibos. Sin fuente utilizable503, no éxito falso.
- Tests nuevos: ResolutionReceiptIntegrationTest (PostgreSQL16, paralelismo,
  rollback, reentrega tras perder respuesta, conflicto/reinicio) y
  ContextResolutionControllerTest (auth/ProblemDetail/versión/límite).
- Verificar: ./mvnw -f services/external-data/pom.xml -B
  -Dtest=ResolutionReceiptIntegrationTest,ContextResolutionControllerTest test.
- [x] Hecho: pruebas automatizadas propias correctas; evidencia en verificacion.md.

## 2. Resolución desde copias locales de013

- Archivos propios: resolution/ContextResolver y adaptadores a CatalogStore,
  WeatherStore/WeatherEligibility. Sin HTTP durante la resolución ni otra BD.
  Geo y política vigente de territorios/radio/candidatos, sin nuevas puntuaciones.
  La foto no cambia por refrescar catálogos; fuente vieja conserva edad/calidad.
  Weather nulo implica motivo explícito en la fuente AEMET, nunca cero inventado.
- Tests: ContextResolverTest/ContextResolutionIntegrationTest:0/1/Ndistritos,
  fronteras,6h/25km,datos futuros,opcionales,fuente caducada/ausente y repetición
  con catálogo nuevo devuelve respuesta antigua. Verificar ambos con -Dtest.
- [x] Hecho: pruebas automatizadas propias correctas; evidencia en verificacion.md.

## 3. Entrega y commit de foto antes de completar publicación

- Solo src/.../urbancontext: evento propio ContextResolutionRequested y puente
  síncrono desde IncidentCreated dentro de su transacción; eventId se genera
  una vez y queda persistido con esa publicación. No ampliar el evento de P2
  ni generar un id nuevo en cada intento del listener.
- ContextDeliveryListener asíncrono tras commit, sin JDBC retenida durante
  deliverAndRead. Validar DTO obligatorio; transacción corta inserta foto si no
  existe y retorna después del commit. Red/503/commit fallido quedan pendientes.
  Rechazado/ilegible usa failed_events común; replay manual puede dejar foto
  ausente (D-UC7), sin callback ni transporte duplicado. Modo local por defecto en aplicación; remoto por defecto en Compose.
- Migraciones nuevas solo de P5 para foto/origen/referencia; no alterar
  migraciones integradas ni tablas P2. DTO espejo y configuración de destino.
- Tests: ContextDeliveryIntegrationTest/ContextRestartIntegrationTest:alta201
  no bloqueada, HTTP fuera de transacción, id estable, reentrega/commit fallido,
  reinicio, failed_events/ausencia, una sola foto y selección intacta.
  Simular solo fronteras ServiceDeliveryClient/CurrentUserService.
- Verificar esos tests, ModularityTests y OpenApiContractTest.
- [x] Hecho: pruebas automatizadas propias correctas; evidencia en verificacion.md.

## 4. Unión/separación y selección históricas

- Solo urbancontext: consumidores IncidentsMerged/IncidentReportSplit y
  referencia operativa→origen de foto. Conservar F-A/F-B y su selección; split
  guarda referencia aunque llegue antes que foto. Ausencia no hereda foto del
  superviviente. No idOf(UUID absorbida), repositorios P2 ni cambios en eventos.
  Origen inicialmente desconocido si merge precede a split: completar la referencia
  tardía sin reactivar la operativa. Serializar foto/referencia por origen en una
  transacción corta, usando el patrón advisory lock PostgreSQL ya presente. Los
  instantes de proyección se hacen monótonos por incidencia, incluso con reloj atrasado.
- URBAN_CONTEXT_ASSET_SELECTED conserva withIncident(uuid operativo), sin
  selección externa. Mantener permisos reales existentes al leer y seleccionar.
- UrbanContextMergeSplitIntegrationTest y regresiones de acceso/selección:
  desorden, split antes de foto,0/1/Nterritorios y UUID de auditoría correcto.
- [x] Hecho: pruebas automatizadas propias correctas; evidencia en verificacion.md.

## 5. Distritos paginados y transición de la fachada

- Externo: DistrictCatalogController/Service; GET /internal/v1/districts con
  clave de servicio,pageSize1–100/pageToken. Items mínimos externalId/name/version
  y nextPageToken; cursor opaco vinculado a versión/último id, sin mezclar
  versiones entre páginas. No ruta pública que necesite otra autenticación JWT.
- Monolito urbancontext: DistrictCatalogSync y almacén local por id externo y
  versión. Publicar solo al completar todas las páginas; fallo conserva copia
  anterior. Mantener DistrictOption y fachada pública actuales, sin tocar search.
- IncidentDistrictsChanged: incidentId+conjunto completo districtIds+occurredAt,
  vacío=ninguno; solo proyección más nueva. Conservar datos/importación locales
  hasta acreditar copia/consumo y aprobar el cambio de modo.
- DistrictCatalogPaginationTest/DistrictSyncIntegrationTest y regresiones de
  proyección: página/versión, fallo parcial, idempotencia,0/1/N y orden de eventos.
- [x] Código de catálogo/sincronización y cobertura incorporados. Verificación
  automatizada y comprobación desplegada se distinguen en verificacion.md.

## 6. Operación, contrato y entrega final

- Comandos Windows en comandos-validacion-integrada-windows.md y overlay opt-in
  services/external-data/compose.integrated-validation.yml, verificado por
  compose.test.mjs: todos los contenedores/puertos/volúmenes separados de Exp2.
  No cambia configuración de entrega ni contratos de otros bloques.

- Compose/.env solo variables consumidas por P5; README/runbook, OpenAPI externo
  y snapshot monolito si cambia API, C4/workspace.dsl, architecture.md y deudas.
  Sin claves/URLs temporales/coordenadas en logs o etiquetas. Reutilizar
  Micrometer/Actuator/Resilience4j y observabilidad; ninguna dependencia nueva.
- Integración de visualización meteorológica: proponer campo weather opcional
  en UrbanContextResponse, sin convertir UrbanSource municipal en un descargador
  AEMET. Aprobado expresamente en esta revisión: modelo/panel propios
  frontend/src/features/urbancontext/model.ts,UrbanContextPanel.tsx y sus tests,
  tipos regenerados con el mecanismo vigente. Javier revisa esta integración;
  no tocar navegación/sesión ni pantallas de otros bloques. La visualización
  está aprobada; su validación desplegada se registra por separado.
- Tests de caída/reinicio del despliegue aislado sin proveedores en CI; fuentes
  reales solo con aprobación/clave del responsable y fuera de Exp2. Métricas
  de entregas/recibos/calidad/distritos para #389, sin resultados inventados.
- Verificar servicios con verify completo, ./mvnw -B verify, contratos OpenAPI
  con mecanismos del repo, ModularityTests, Compose y Dockerfile habitual.
  Diff/status antes de commits pequeños en inglés y PR de código desde develop.
- [x] Código, contratos, C4/configuración y verificación automatizada incorporados;
  comprobación aislada de salud/recuperación sin proveedores ejecutada y documentada.
- [ ] Validación integrada con fuentes reales, fotos/historia y consumidor del
  panel; despliegue/medición final de #389. Ver cierre-entrega.md y el runbook.

## Criterios y reparto

CA1/2→pasos1–3(recibos/entrega/commit);CA3/4→paso4(historia/ausencia/split);
CA5/6→pasos3/5(distritos/contrato);CA7/8→pasos5/6(transición/operación).
Revisar el texto exacto de spec.md; tests propuestos no acreditan un criterio.

P5 implementa sus dos lados y migraciones propias. Nacho revisa cliente/destino/
operación; Fernando identidad/eventos; Javier DTO/distritos; José auditoría
coexistente. No modificar identity/incidents/lifecycle/search/audit ni frontend
fuera de la propuesta explícita del panel P5, sujeta a revisión de Javier.
Si una prueba exige ampliar esos módulos, parar y coordinar primero.
Relleno(D-UC5) y revisión de fotos degradadas(D-UC6) aplazados; RF04/#335 después
del microservicio. Sin nuevos índices, PostGIS, caché, broker ni modelos/RAG.
