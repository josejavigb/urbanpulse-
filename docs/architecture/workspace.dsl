/*
 * UrbanPulse - Modelo C4 (Structurizr DSL)
 *
 * Fuente única de verdad de la arquitectura. Los diagramas se GENERAN a partir del
 * modelo: no se dibujan a mano. Cada cambio arquitectónico relevante actualiza este
 * fichero, el ADR correspondiente y las pruebas (pauta del enunciado).
 *
 * Convención de alcance:
 *   - Sin tag "Futuro"  -> entra en la versión preliminar (v0.1, web mobile-first).
 *   - Tag "Futuro"      -> previsto por el enunciado, aún no implementado.
 *     Se dibuja con borde discontinuo y semitransparente.
 *   - Tag "Operación"   -> herramienta de operación (métricas, paneles y pruebas de carga), no parte de la
 *     aplicación (ADR-0027). Solo sale en la vista "Operacion".
 */
workspace "UrbanPulse" "Plataforma de gestión inteligente de incidencias urbanas (Málaga)." {

    !identifiers hierarchical

    // Decisiones de arquitectura (formato MADR). Ver adrs/README.md.
    !adrs adrs madr

    model {

        # ------------------------------------------------------------------
        # Personas (actores del enunciado, sección 2)
        # ------------------------------------------------------------------
        ciudadano = person "Ciudadano" "Registra incidencias con ubicación y evidencias, y consulta su estado."
        operador = person "Operador municipal" "Valida, rechaza, clasifica, prioriza y asigna incidencias."
        tecnico = person "Técnico" "Acepta trabajos, actualiza el progreso y documenta la resolución."
        administrador = person "Administrador" "Gestiona usuarios, roles, categorías, departamentos y fuentes."
        auditor = person "Auditor" "Consulta la auditoría de las incidencias; solo lee (ADR-0021, spec identity/013). Su panel lee del servicio de auditoría (DD-003)."

        # ------------------------------------------------------------------
        # Sistema en alcance
        # ------------------------------------------------------------------
        urbanPulse = softwareSystem "UrbanPulse" "Registra, valida, asigna y hace seguimiento de incidencias urbanas, enriquecidas con contexto territorial." {

            app = container "Aplicación web" "Interfaz mobile-first para todos los roles: reportar, validar, asignar y resolver incidencias." "React + TypeScript (Vite, Leaflet)" "App"

            api = container "Backend API" "Expone la API REST, aplica reglas de negocio, máquina de estados y permisos (JWT)." "Spring Boot (Java 17)" {
                // Un componente por bloque funcional (P1–P5): cada uno es un paquete-módulo de dominio
                // (ADR-0003), cuyas fronteras verifica Spring Modulith.
                // El paquete transversal "shared" (errores, X-Request-ID, geo) no se dibuja: lo usan todos.
                identityModule = component "identity" "Usuarios, roles y autenticación; categorías, departamentos y auditoría (P1)." "Spring (módulo de dominio)"
                incidentsModule = component "incidents" "Crea y consulta incidencias, localización y adjuntos; publica IncidentCreated (P2)." "Spring (módulo de dominio)"
                lifecycleModule = component "lifecycle" "Valida, rechaza, prioriza y asigna; historial de estados y notificaciones (P3)." "Spring (módulo de dominio)"
                searchModule = component "search" "Filtros, estadísticas, duplicados y análisis zonal (P4)." "Spring (módulo de dominio)"
                urbanContextModule = component "urbancontext" "Barrio/distrito, activo urbano probable y contexto externo con degradación controlada (P5)." "Spring (módulo de dominio)"
            }

            db = container "Base de datos" "Incidencias, usuarios, historial de estados, activos urbanos y contexto." "PostgreSQL 16" "Database"

            adjuntos = container "Almacén de adjuntos" "Fotos y vídeos de las incidencias, fuera de la base relacional (RF05)." "Sistema de ficheros (volumen Docker)" "Storage"
            objetos = container "Almacén de objetos" "Depósito privado con las fotos y los vídeos nuevos; los anteriores se siguen leyendo del disco (ADR-0031)." "API S3 (SeaweedFS en local, Amazon S3 en el despliegue)" "Storage"

            // Segunda iteración (DD-001, ADR-0022): dos servicios con su base de datos, cada una en su
            // contenedor. La web la sirve nginx, que reparte /api al monolito y /audit/api a la auditoría.
            auditService = container "Servicio de auditoría" "Recibe los eventos del monolito, guarda el registro de solo añadir (spec lifecycle/020) y sirve sus consultas e indicadores al auditor y al administrador (spec lifecycle/024)." "Spring Boot (Java 17)"
            auditDb = container "Base de datos de la auditoría" "Registro de eventos de solo añadir y tablas resumen de los indicadores." "PostgreSQL 16" "Database"
            externalDataService = container "Servicio de datos externos" "Ingesta municipal/AEMET programada y resolución idempotente desde copias locales (specs urbancontext/013–014). Salud y métricas propias." "Spring Boot (Java 17)"
            externalDataDb = container "Base de datos de datos externos" "Catálogos versionados, observaciones AEMET, estado de refresco y recibos de resolución; sin acceso a la BD del monolito." "PostgreSQL 16" "Database"

            // Operación (ADR-0027, spec shared/001): perfiles observability y loadtest de Docker Compose
            prometheus = container "Prometheus" "Lee y guarda las métricas del backend, del servicio de auditoría y de PostgreSQL, y evalúa las alertas." "Prometheus" "Operación"
            grafana = container "Grafana" "Paneles del servicio, de la base de datos y de la resiliencia." "Grafana" "Operación"
            postgresExporter = container "Exportador de PostgreSQL" "Traduce las estadísticas de PostgreSQL a métricas de Prometheus." "postgres_exporter" "Operación"
            k6 = container "k6" "Genera carga contra la API y envía sus métricas de cliente a Prometheus." "k6" "Operación"
        }

        # ------------------------------------------------------------------
        # Sistemas externos (uno por sistema real, nunca una caja comodín)
        # ------------------------------------------------------------------
        datosAbiertos = softwareSystem "Datos Abiertos del Ayuntamiento de Málaga" "Distritos, barrios y capas de activos urbanos (paradas EMT, contenedores, semáforos...)." "Externo"

        meteo = softwareSystem "AEMET OpenData" "Observaciones meteorológicas con estación, instante y unidades verificadas para el contexto (DD-002, ADR-0017 aceptado)." "Externo"


        correo = softwareSystem "Servicio de correo" "Entrega notificaciones a los usuarios (RF14). En local, Mailpit (ADR-0013)." "Externo"


        # ------------------------------------------------------------------
        # Relaciones (se declaran a nivel de contenedor; las de contexto se deducen)
        # Formato: origen -> destino "intención" "tecnología" "tags"
        # ------------------------------------------------------------------
        ciudadano -> urbanPulse.app "Reporta incidencias, adjunta evidencias y consulta su estado"
        operador -> urbanPulse.app "Valida, prioriza y asigna incidencias"
        tecnico -> urbanPulse.app "Actualiza el progreso y documenta la resolución"
        administrador -> urbanPulse.app "Gestiona usuarios, roles, categorías, departamentos y fuentes"

        urbanPulse.app -> urbanPulse.api "Envía peticiones de la aplicación" "HTTPS/JSON (REST)"
        urbanPulse.api -> urbanPulse.db "Lee y escribe incidencias, usuarios e historial" "JDBC"
        urbanPulse.api -> urbanPulse.adjuntos "Guarda y recupera fotos y vídeos" "E/S de ficheros"
        urbanPulse.api -> urbanPulse.objetos "Guarda y recupera las fotos y los vídeos nuevos" "HTTPS (API S3)"

        urbanPulse.api -> datosAbiertos "Importa límites territoriales y activos urbanos" "HTTPS (CSV/GeoJSON)"
        urbanPulse.api -> correo "Solicita el envío de notificaciones de cambio de estado" "SMTP"
        correo -> ciudadano "Entrega avisos de cambio de estado" "Email"

        # Segunda iteración (DD-001; ADR-0022 y ADR-0023)
        auditor -> urbanPulse.app "Consulta el registro de auditoría y su panel (solo lectura)"
        urbanPulse.app -> urbanPulse.auditService "Consulta la auditoría (/audit/api, que reparte el proxy de la web: Vite en local, nginx en producción)" "HTTPS/JSON (REST)"
        urbanPulse.api -> urbanPulse.auditService "Envía los eventos de auditoría desde el registro de eventos (spec lifecycle/022)" "HTTP/JSON (outbox, clave de servicio)"
        urbanPulse.api -> urbanPulse.externalDataService "Pide contexto y confirma su foto antes de completar la publicación" "HTTP/JSON (outbox, clave de servicio)"
        urbanPulse.auditService -> urbanPulse.auditDb "Guarda el registro y lee las tablas resumen" "JDBC"
        urbanPulse.externalDataService -> urbanPulse.externalDataDb "Persiste catálogos, meteorología y recibos reproducibles" "JDBC"
        urbanPulse.externalDataService -> datosAbiertos "Refresca distritos, barrios y activos urbanos" "HTTPS (GeoJSON/JSON EMT)"
        urbanPulse.externalDataService -> meteo "Refresca observaciones horarias AEMET con cuota y cadencia" "HTTPS/JSON"

        # Operación (ADR-0027)
        urbanPulse.prometheus -> urbanPulse.api "Lee las métricas cada 15 s (/actuator/prometheus, puerto de gestión)" "HTTP"
        urbanPulse.prometheus -> urbanPulse.auditService "Lee las métricas cada 15 s (/actuator/prometheus, puerto de gestión)" "HTTP"
        urbanPulse.prometheus -> urbanPulse.externalDataService "Descubre el servicio por DNS y lee sus métricas internas" "HTTP"
        urbanPulse.prometheus -> urbanPulse.postgresExporter "Lee las métricas de PostgreSQL cada 15 s" "HTTP"
        urbanPulse.postgresExporter -> urbanPulse.db "Consulta las estadísticas" "SQL"
        urbanPulse.grafana -> urbanPulse.prometheus "Consulta las series de los paneles" "HTTP (PromQL)"
        urbanPulse.k6 -> urbanPulse.api "Envía peticiones de prueba" "HTTP/JSON (REST)"
        urbanPulse.k6 -> urbanPulse.prometheus "Envía sus métricas de cliente" "HTTP (remote write)"

        # Relaciones entre bloques del backend (propiedad por bloque en AGENTS.md; eventos en ADR-0004).
        # Se declaran DESPUÉS de las de contenedor para que el diagrama de contenedores
        # conserve las descripciones de arriba en lugar de deducirlas de aquí.
        urbanPulse.app -> urbanPulse.api.identityModule "Inicia sesión y administra usuarios y catálogos" "HTTPS/JSON (REST)"
        urbanPulse.app -> urbanPulse.api.incidentsModule "Crea y consulta incidencias" "HTTPS/JSON (REST)"
        urbanPulse.app -> urbanPulse.api.lifecycleModule "Valida, rechaza y asigna incidencias" "HTTPS/JSON (REST)"
        urbanPulse.app -> urbanPulse.api.searchModule "Busca, filtra y consulta estadísticas" "HTTPS/JSON (REST)"
        urbanPulse.app -> urbanPulse.api.urbanContextModule "Consulta el contexto urbano de una incidencia" "HTTPS/JSON (REST)"

        urbanPulse.api.incidentsModule -> urbanPulse.api.identityModule "Obtiene el usuario actual y las categorías" "Llamada Java"
        urbanPulse.api.lifecycleModule -> urbanPulse.api.incidentsModule "Consulta y cambia el estado de incidencias" "Llamada Java"
        urbanPulse.api.lifecycleModule -> urbanPulse.api.incidentsModule "Implementa TechnicianIncidentAccess (ámbito del técnico, spec incidents/011)" "Llamada Java"
        urbanPulse.api.lifecycleModule -> urbanPulse.api.identityModule "Obtiene el usuario actual, comprueba departamentos y lee correos" "Llamada Java"
        urbanPulse.api.searchModule -> urbanPulse.api.incidentsModule "Escucha IncidentCreated y lee incidencias" "Evento en proceso"
        urbanPulse.api.searchModule -> urbanPulse.api.incidentsModule "Une incidencias desde un candidato de duplicado (ADR-0029)" "Llamada Java" "Futuro"
        urbanPulse.api.searchModule -> urbanPulse.api.lifecycleModule "Filtra por departamento con AssignmentService (la bandeja, por lotes), escucha los eventos de estado, prioridad y asignación y rellena el panel con el método paginado (ADR-0019 y ADR-0035)" "Llamada Java y evento en proceso"
        urbanPulse.api.searchModule -> urbanPulse.api.urbanContextModule "Lista distritos y filtra lotes acotados por distrito (ADR-0015)" "Llamada Java"
        urbanPulse.api.urbanContextModule -> urbanPulse.api.incidentsModule "Escucha IncidentCreated para enriquecerla" "Evento en proceso"

        urbanPulse.api.identityModule -> urbanPulse.db "Lee y escribe usuarios, catálogos y auditoría" "JDBC"
        urbanPulse.api.incidentsModule -> urbanPulse.db "Lee y escribe incidencias y metadatos de adjuntos" "JDBC"
        urbanPulse.api.lifecycleModule -> urbanPulse.db "Lee y escribe cambios de estado, asignaciones y notificaciones" "JDBC"
        urbanPulse.api.searchModule -> urbanPulse.db "Consulta incidencias y guarda candidatos a duplicado" "JDBC"
        urbanPulse.api.urbanContextModule -> urbanPulse.db "Lee y escribe activos, contexto y observaciones" "JDBC"
        urbanPulse.api.incidentsModule -> urbanPulse.adjuntos "Guarda y recupera fotos y vídeos" "E/S de ficheros"
        urbanPulse.api.incidentsModule -> urbanPulse.objetos "Guarda y recupera las fotos y los vídeos nuevos" "HTTPS (API S3)"

        urbanPulse.api.urbanContextModule -> datosAbiertos "Importa límites territoriales y activos urbanos" "HTTPS (CSV/GeoJSON)"
        urbanPulse.api.lifecycleModule -> correo "Solicita el envío de notificaciones" "SMTP"
        urbanPulse.api.identityModule -> urbanPulse.auditService "Envía las AuditableAction con el sobre común (ADR-0023, spec lifecycle/022)" "HTTP/JSON (outbox)"
        urbanPulse.api.urbanContextModule -> urbanPulse.externalDataService "Resuelve por outbox y conserva fotos históricas locales (ADR-0023)" "HTTP/JSON"
    }

    views {

        # Visión objetivo (incluye lo previsto, marcado como Futuro)
        systemContext urbanPulse "Contexto" "Contexto de UrbanPulse: actores y sistemas externos." {
            title "[Contexto] UrbanPulse - visión objetivo"
            include *
            autoLayout lr
        }

        container urbanPulse "Contenedores" "Contenedores de UrbanPulse." {
            title "[Contenedores] UrbanPulse - visión objetivo"
            include *
            exclude "element.tag==Operación"
            autoLayout lr
        }

        # Alcance de la versión preliminar (v0.1): mismas vistas sin lo marcado como Futuro.
        # (No se usan vistas "filtered" porque no admiten autoLayout en la vista base.)
        systemContext urbanPulse "ContextoPreliminar" "Contexto de la versión preliminar (v0.1)." {
            title "[Contexto] UrbanPulse - versión preliminar (v0.1)"
            include *
            exclude "element.tag==Futuro"
            exclude "relationship.tag==Futuro"
            autoLayout lr
        }

        container urbanPulse "ContenedoresPreliminar" "Contenedores de la versión preliminar (v0.1)." {
            title "[Contenedores] UrbanPulse - versión preliminar (v0.1)"
            include *
            # El servicio de auditoría llegó después de la v0.1
            exclude urbanPulse.auditService urbanPulse.auditDb
            exclude urbanPulse.externalDataService urbanPulse.externalDataDb
            # Y el almacén de objetos, con la spec incidents/019
            exclude urbanPulse.objetos
            exclude "element.tag==Futuro"
            exclude "relationship.tag==Futuro"
            exclude "element.tag==Operación"
            autoLayout lr
        }

        container urbanPulse "Operacion" "Herramientas de operación de los servicios (ADR-0027)." {
            title "[Contenedores] UrbanPulse - observabilidad y pruebas de carga"
            include "element.tag==Operación"
            include urbanPulse.api urbanPulse.db urbanPulse.auditService
            include urbanPulse.externalDataService urbanPulse.externalDataDb
            autoLayout lr
        }

        component urbanPulse.api "Componentes" "Bloques funcionales del backend (P1–P5)." {
            title "[Componentes] Backend API - bloques funcionales"
            include *
            exclude "element.tag==Operación"
            autoLayout lr
        }

        styles {
            element "Element" {
                color #ffffff
            }
            element "Person" {
                shape Person
                background #08427b
            }
            element "Software System" {
                background #1168bd
            }
            element "Container" {
                background #438dd5
            }
            element "Component" {
                background #85bbf0
                color #000000
            }
            element "App" {
                shape WebBrowser
            }
            element "Database" {
                shape Cylinder
            }
            element "Storage" {
                shape Folder
            }
            element "Externo" {
                background #999999
            }
            element "Futuro" {
                border dashed
                opacity 50
            }
            element "Operación" {
                background #6b4f9e
            }
            relationship "Futuro" {
                style dashed
                opacity 50
            }
        }
    }
}
