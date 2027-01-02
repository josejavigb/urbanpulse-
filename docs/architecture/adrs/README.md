# Architecture Decision Records (ADR)

Por qué UrbanPulse está construido como está. El *qué* está en el modelo C4 (`../workspace.dsl`); el *por qué*, aquí.

Structurizr importa estos ficheros (`!adrs adrs madr`) y los muestra en la pestaña **Decisions**. Solo se importan los que empiezan por 4 dígitos, así que este README y `template.md` no aparecen.

## Índice

| ADR | Decisión | Estado | Afecta a |
|---|---|---|---|
| [0001](0001-arquitectura-base-y-stack-tecnologico.md) | Monolito Spring Boot + PostgreSQL; código por capas; JWT manual; `ddl-auto: update` | accepted | Todos |
| [0002](0002-documentar-arquitectura-como-codigo.md) | C4 en Structurizr + ADR en Markdown (MADR) en esta carpeta | accepted | Todos |
| [0003](0003-monolito-modular-por-dominio.md) | Monolito modular por dominio, verificado con Spring Modulith. **Sustituye la organización por capas de 0001** | accepted | Backend (P1–P5) |
| [0004](0004-eventos-de-dominio-en-proceso.md) | Eventos de dominio en proceso entre módulos | accepted | P2, P3, P4, P5 |
| [0005](0005-postgresql-con-migraciones-flyway.md) | Migraciones Flyway. **Sustituye `ddl-auto: update` de 0001** | accepted | Todos los módulos |
| [0006](0006-calculo-geoespacial-en-la-aplicacion.md) | Haversine y punto-en-polígono en Java (sin PostGIS en v1) | accepted | P4, P5 |
| [0007](0007-autenticacion-jwt-con-spring-security.md) | JWT con Spring Security. **Rechazado: se queda el JWT manual de 0001** | rejected | P1 (y permisos en todos) |
| [0008](0008-convenciones-api-rest-y-contrato-openapi.md) | Convenciones REST + snapshot OpenAPI | accepted | Backend y frontend |
| [0009](0009-frontend-spa-react-typescript-movil.md) | Cliente móvil React Native | superseded by 0012 | Frontend |
| [0010](0010-almacenamiento-de-adjuntos-tras-un-puerto.md) | Adjuntos en disco detrás de un puerto (S3 después) | superseded by 0031 | P2 |
| [0011](0011-estrategia-de-pruebas-y-ci.md) | Pirámide de pruebas + CI obligatoria | accepted | Todos |
| [0012](0012-frontend-web-react-typescript-con-leaflet.md) | Cliente web React + TS mobile-first con mapas Leaflet. **Sustituye a 0009 y a la parte de cliente de 0011** | accepted | Frontend |
| [0013](0013-canal-de-correo-para-notificaciones.md) | Correo como segundo canal de notificaciones: Spring Mail por SMTP configurable y Mailpit en local | accepted | P3, P1 |
| [0014](0014-permitir-que-search-consulte-las-asignaciones-de-lifecycle.md) | `search` usa solo `lifecycle.AssignmentService.incidentIdsAssignedTo` para filtrar por departamento (RF07) | superseded by 0019 | P4, P3 |
| [0015](0015-permitir-que-search-consulte-el-contexto-urbano.md) | `search` lista distritos y filtra lotes acotados mediante `UrbanContextService` (RF07) | accepted (2026-11-02) | P4, P5 |
| [0016](0016-permitir-respuesta-acotada-sin-cursor-para-el-mapa.md) | RF08 devuelve puntos limitados y truncado explícito, como excepción exclusiva al cursor de ADR-0008 | accepted (2026-12-02) | search, incidents, frontend |
| [0017](0017-incorporar-observaciones-aemet-al-contexto.md) | Observaciones AEMET con procedencia temporal y foto reproducible, derivado de DD-002 | accepted (2026-12-30) | urbancontext |
| [0018](0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md) | Columna `uuid` estable e inmutable en `incidents`, junto al `Long` (que sigue como clave y en las URL); `IncidentCreated` lleva `incidentUuid`; fachada `uuidOf`/`idOf`. Deriva de DD-001 §6.2 y DD-004 §8 | accepted (2026-12-08) | incidents (P2) |
| [0019](0019-ampliar-lo-que-search-puede-usar-de-lifecycle.md) | `search` usa de `lifecycle` `incidentIdsAssignedTo`, los eventos de estado, prioridad y asignación y las fechas de resolución y cierre paginadas, con el departamento activo, para el relleno (panel del DD-006). **Sustituye a 0014** | accepted (2026-12-06) | P4, P3 |
| [0020](0020-servicio-de-auditoria-con-base-de-datos-propia.md) | Servicio de auditoría con su propia base de datos (`audit-db`), alimentado por HTTP desde el registro de eventos del monolito; registro de solo añadir y tablas resumen como modelo de lectura de CQRS, derivado de DD-003 | accepted (2026-12-08) | Servicio de auditoría, identity, frontend |
| [0021](0021-rol-auditor-de-solo-lectura.md) | Rol `AUDITOR`, de solo lectura de la auditoría; con `ADMIN`, los únicos que acceden al panel de auditoría, derivado de DD-003 | accepted (2026-12-08) | identity, frontend |
| [0022](0022-separar-auditoria-y-datos-externos-en-servicios.md) | Monolito para el núcleo más dos servicios (auditoría y datos externos), una base de datos por servicio en su contenedor y nginx en el frontend. Deriva del DD-001; **sustituye en parte a 0003** (el monolito deja de ser el único proceso) | accepted (2026-12-08) | Todos |
| [0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md) | HTTP enviado desde el registro de eventos (*Transactional Outbox*), reenvío periódico, sobre común con `eventId` e `incidentUuid`, receptores idempotentes, tabla de eventos fallidos y clave de servicio. Deriva del DD-001; **amplía 0004** | accepted (2026-12-08) | Todos |
| [0024](0024-firmar-los-tokens-con-rs256.md) | Tokens firmados con RS256: `identity` tiene la clave privada y cada servicio verifica con la pública. Deriva del DD-001; **modifica la firma del token de 0001** | accepted (2026-12-08) | P1 y servicios |
| [0025](0025-resiliencia-comun-con-resilience4j.md) | Resilience4j en el monolito y en datos externos: tiempos de espera, *Retry* y *Circuit Breaker*; *Rate Limiter* y *Bulkhead* solo si los piden el DD-002 o el DD-005. Deriva del DD-001 | accepted (2026-12-08) | Monolito y datos externos |
| [0026](0026-repetir-operaciones-con-idempotency-key.md) | Cabecera `Idempotency-Key` para repetir sin duplicar las operaciones del usuario que la declaren. Deriva del DD-001; **complementa 0008** | accepted (2026-12-08) | Todos |
| [0027](0027-observabilidad-y-pruebas-de-carga.md) | Actuator, Micrometer y Prometheus en cada servicio con puerto de gestión interno, logs JSON con el formato de Spring Boot, Prometheus, Grafana y `postgres_exporter` en el perfil `observability`, y k6 en contenedor con *remote write*. Deriva del DD-007 | accepted (2026-12-08) | Todos |
| [0028](0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md) | Subida de adjuntos con reserva `PENDING`, `Idempotency-Key` por fichero (opcional), 202 y conciliación, cuotas y saneado de EXIF. Deriva del DD-005; **complementa 0010** (añade MOV a sus formatos) y aplica por primera vez 0026 con desviaciones declaradas | accepted (2026-12-08) | P2 (incidents) |
| [0029](0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md) | Reporte del ciudadano separado de la incidencia operativa: varios reportes por incidencia, unión del operador desde un candidato y separación reversible. Deriva del DD-004 | accepted (2026-12-20) | P2, P3, P4, P5 |
| [0031](0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md) | Adjuntos en un almacén privado compatible con S3 (SeaweedFS en local, Amazon S3 en el despliegue), con subida y descarga por el backend; los anteriores se siguen leyendo del disco. Deriva del DD-005; **sustituye a 0010** | accepted (2026-12-28) | P2 (incidents) |
| [0032](0032-guardar-en-cache-el-tiempo-en-cada-estado.md) | Caché en la memoria del servicio de auditoría para el tiempo en cada estado, con Caffeine y 60 s. Es la excepción que prevé el 0027, con su medición | accepted (2026-12-29) | P3 (auditoría) |
| [0033](0033-guardar-en-cache-los-indicadores-del-panel.md) | Caché en memoria, con Caffeine y Spring Cache, para los indicadores del panel sin límite de departamento: 30 s y 100 resultados. Deriva del DD-006 y aplica la condición de 0027 (solo con una medición) | accepted (2026-12-29) | P4 (search) |
| [0034](0034-compartir-geo-por-proceso.md) | Copias puras equivalentes por proceso; amplía 0006 sin reescribirlo | accepted (2026-12-30) | P5 |
| [0035](0035-filtrar-por-departamento-en-lotes.md) | La bandeja filtra por departamento preguntando a `lifecycle` por cada lote de ids, como con el distrito. **Amplía 0019** | proposed (2027-01-01) | P4, P3 |

0016 está aceptado e integrado. 0017 aceptado por Fernando y Nacho el 30/12/2026 en #402.

**Estado:** 0003 y 0005 están aceptados y sustituyen partes de 0001 (organización del código y esquema de base de datos). 0004, 0006, 0010 y 0013 se aceptaron el 2026-10-30 (issue #12), con lo que ya estaba implantado. 0007 está rechazado para la v1: manda el JWT manual de 0001, y se puede retomar con un ADR nuevo al desplegar en AWS. 0014 se aceptó el 2026-11-02 y lo sustituye 0019, aceptado el 2026-12-06. 0018, 0020, 0021 y 0028 (con al menos dos aprobaciones en sus PR, #292, #298 y #313) y de 0022 a 0027 (DD-001 y DD-007) se aceptaron el 2026-12-08: 0022 sustituye en parte a 0003, 0023 amplía 0004, 0024 cambia la firma del token de 0001 y 0026 complementa 0008 y 0028 amplía los formatos de 0010 (MOV), sin reescribirlos. Las decisiones de los servicios nuevos (0020, 0022 a 0025) se implantan en la etapa 4. 0031 se aceptó el 2026-12-28 y sustituye a 0010; implantado con la spec `incidents/019`. 0032 se aceptó el 2026-12-29 (#413), implantado con la spec `lifecycle/025`. 0033 se aceptó el 2026-12-29 (#420), implantado con la spec `search/015`.

## Proceso

1. **¿Merece ADR?** Sí, si cambiarlo después es costoso, afecta a varios módulos o a un atributo de calidad (rendimiento, seguridad, disponibilidad…). No, para nombres de clases o detalles internos de un módulo.
2. Copia `template.md` a `NNNN-titulo-corto.md`, con el siguiente número libre, y déjalo en `status: proposed`.
3. Si cambia la estructura (contenedores, componentes o sistemas externos), actualiza `../workspace.dsl` en el mismo PR.
4. Pasa a `accepted` cuando el PR lo aprueben al menos 2 personas.
5. **No reescribas un ADR aceptado.** Crea uno nuevo que lo sustituya y cambia el antiguo a `status: superseded by NNNN`.

Con IA: la skill `adr` (en `.agents/skills/adr/`) guía este proceso.
