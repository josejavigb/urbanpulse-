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
| [0010](0010-almacenamiento-de-adjuntos-tras-un-puerto.md) | Adjuntos en disco detrás de un puerto (S3 después) | accepted | P2 |
| [0011](0011-estrategia-de-pruebas-y-ci.md) | Pirámide de pruebas + CI obligatoria | accepted | Todos |
| [0012](0012-frontend-web-react-typescript-con-leaflet.md) | Cliente web React + TS mobile-first con mapas Leaflet. **Sustituye a 0009 y a la parte de cliente de 0011** | accepted | Frontend |
| [0013](0013-canal-de-correo-para-notificaciones.md) | Correo como segundo canal de notificaciones: Spring Mail por SMTP configurable y Mailpit en local | accepted | P3, P1 |
| [0014](0014-permitir-que-search-consulte-las-asignaciones-de-lifecycle.md) | `search` usa solo `lifecycle.AssignmentService.incidentIdsAssignedTo` para filtrar por departamento (RF07) | accepted (2026-11-02) | P4, P3 |
| [0015](0015-permitir-que-search-consulte-el-contexto-urbano.md) | `search` lista distritos y filtra lotes acotados mediante `UrbanContextService` (RF07) | accepted (2026-11-02) | P4, P5 |
| [0016](0016-permitir-respuesta-acotada-sin-cursor-para-el-mapa.md) | RF08 devuelve puntos limitados y truncado explícito, como excepción exclusiva al cursor de ADR-0008 | accepted (2026-12-02) | search, incidents, frontend |
| [0017](0017-incorporar-observaciones-aemet-al-contexto.md) | Observaciones AEMET con procedencia temporal y foto reproducible, derivado de DD-002 | proposed | urbancontext |
| [0020](0020-servicio-de-auditoria-con-base-de-datos-propia.md) | Servicio de auditoría con su propia base de datos (`audit-db`), alimentado por HTTP desde el registro de eventos del monolito; registro de solo añadir y tablas resumen como modelo de lectura de CQRS, derivado de DD-003 | proposed | Servicio de auditoría, identity, frontend |
| [0021](0021-rol-auditor-de-solo-lectura.md) | Rol `AUDITOR`, de solo lectura de la auditoría; con `ADMIN`, los únicos que acceden al panel de auditoría, derivado de DD-003 | proposed | identity, frontend |

0016 pertenece a la [PR #181](https://github.com/josejavigb/urbanpulse-/pull/181), todavía sin integrar; su aceptación documental no fusiona esa PR. 0017 sigue como propuesta independiente.

**Estado:** 0003 y 0005 están aceptados y sustituyen partes de 0001 (organización del código y esquema de base de datos). 0004, 0006, 0010 y 0013 se aceptaron el 2026-10-30 (issue #12), con lo que ya estaba implantado. 0007 está rechazado para la v1: manda el JWT manual de 0001, y se puede retomar con un ADR nuevo al desplegar en AWS. 0014 se aceptó el 2026-11-02.

## Proceso

1. **¿Merece ADR?** Sí, si cambiarlo después es costoso, afecta a varios módulos o a un atributo de calidad (rendimiento, seguridad, disponibilidad…). No, para nombres de clases o detalles internos de un módulo.
2. Copia `template.md` a `NNNN-titulo-corto.md`, con el siguiente número libre, y déjalo en `status: proposed`.
3. Si cambia la estructura (contenedores, componentes o sistemas externos), actualiza `../workspace.dsl` en el mismo PR.
4. Pasa a `accepted` cuando el PR lo aprueben al menos 2 personas.
5. **No reescribas un ADR aceptado.** Crea uno nuevo que lo sustituya y cambia el antiguo a `status: superseded by NNNN`.

Con IA: la skill `adr` (en `.agents/skills/adr/`) guía este proceso.
