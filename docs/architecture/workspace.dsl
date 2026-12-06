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
        analista = person "Analista" "Explora indicadores, patrones espaciales y resultados de modelos." "Futuro"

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
        }

        # ------------------------------------------------------------------
        # Sistemas externos (uno por sistema real, nunca una caja comodín)
        # ------------------------------------------------------------------
        datosAbiertos = softwareSystem "Datos Abiertos del Ayuntamiento de Málaga" "Distritos, barrios y capas de activos urbanos (paradas EMT, contenedores, semáforos...)." "Externo"

        meteo = softwareSystem "AEMET OpenData" "Observaciones meteorológicas con estación, instante y unidades verificadas para el contexto (DD-002, ADR-0017 propuesto)." "Externo,Futuro"

        geocodificador = softwareSystem "Servicio de geocodificación" "Convierte coordenadas en dirección normalizada (RF04)." "Externo,Futuro"

        correo = softwareSystem "Servicio de correo" "Entrega notificaciones a los usuarios (RF14). En local, Mailpit (ADR-0013)." "Externo"

        // TODO: tráfico/movilidad y eventos, cuando el equipo elija fuentes concretas.

        # ------------------------------------------------------------------
        # Relaciones (se declaran a nivel de contenedor; las de contexto se deducen)
        # Formato: origen -> destino "intención" "tecnología" "tags"
        # ------------------------------------------------------------------
        ciudadano -> urbanPulse.app "Reporta incidencias, adjunta evidencias y consulta su estado"
        operador -> urbanPulse.app "Valida, prioriza y asigna incidencias"
        tecnico -> urbanPulse.app "Actualiza el progreso y documenta la resolución"
        administrador -> urbanPulse.app "Gestiona usuarios, roles, categorías, departamentos y fuentes"
        analista -> urbanPulse.app "Consulta indicadores y resultados de modelos" "" "Futuro"

        urbanPulse.app -> urbanPulse.api "Envía peticiones de la aplicación" "HTTPS/JSON (REST)"
        urbanPulse.api -> urbanPulse.db "Lee y escribe incidencias, usuarios e historial" "JDBC"
        urbanPulse.api -> urbanPulse.adjuntos "Guarda y recupera fotos y vídeos" "E/S de ficheros"

        urbanPulse.api -> datosAbiertos "Importa límites territoriales y activos urbanos" "HTTPS (CSV/GeoJSON)"
        urbanPulse.api -> meteo "Obtiene contexto meteorológico" "HTTPS/JSON" "Futuro"
        urbanPulse.api -> geocodificador "Normaliza la dirección de la incidencia" "HTTPS/JSON" "Futuro"
        urbanPulse.api -> correo "Solicita el envío de notificaciones de cambio de estado" "SMTP"
        correo -> ciudadano "Entrega avisos de cambio de estado" "Email"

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
        urbanPulse.api.lifecycleModule -> urbanPulse.api.identityModule "Obtiene el usuario actual, comprueba departamentos y lee correos" "Llamada Java"
        urbanPulse.api.searchModule -> urbanPulse.api.incidentsModule "Escucha IncidentCreated y lee incidencias" "Evento en proceso"
        urbanPulse.api.searchModule -> urbanPulse.api.lifecycleModule "Filtra por departamento con AssignmentService.incidentIdsAssignedTo, escucha los eventos de estado, prioridad y asignación y rellena el panel con el método paginado (ADR-0019)" "Llamada Java y evento en proceso"
        urbanPulse.api.searchModule -> urbanPulse.api.urbanContextModule "Lista distritos y filtra lotes acotados por distrito (ADR-0015)" "Llamada Java"
        urbanPulse.api.urbanContextModule -> urbanPulse.api.incidentsModule "Escucha IncidentCreated para enriquecerla" "Evento en proceso"

        urbanPulse.api.identityModule -> urbanPulse.db "Lee y escribe usuarios, catálogos y auditoría" "JDBC"
        urbanPulse.api.incidentsModule -> urbanPulse.db "Lee y escribe incidencias y metadatos de adjuntos" "JDBC"
        urbanPulse.api.lifecycleModule -> urbanPulse.db "Lee y escribe cambios de estado, asignaciones y notificaciones" "JDBC"
        urbanPulse.api.searchModule -> urbanPulse.db "Consulta incidencias y guarda candidatos a duplicado" "JDBC"
        urbanPulse.api.urbanContextModule -> urbanPulse.db "Lee y escribe activos, contexto y observaciones" "JDBC"
        urbanPulse.api.incidentsModule -> urbanPulse.adjuntos "Guarda y recupera fotos y vídeos" "E/S de ficheros"

        urbanPulse.api.urbanContextModule -> datosAbiertos "Importa límites territoriales y activos urbanos" "HTTPS (CSV/GeoJSON)"
        urbanPulse.api.urbanContextModule -> meteo "Obtiene contexto meteorológico" "HTTPS/JSON" "Futuro"
        urbanPulse.api.incidentsModule -> geocodificador "Normaliza la dirección de la incidencia" "HTTPS/JSON" "Futuro"
        urbanPulse.api.lifecycleModule -> correo "Solicita el envío de notificaciones" "SMTP"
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
            exclude "element.tag==Futuro"
            exclude "relationship.tag==Futuro"
            autoLayout lr
        }

        component urbanPulse.api "Componentes" "Bloques funcionales del backend (P1–P5)." {
            title "[Componentes] Backend API - bloques funcionales"
            include *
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
            relationship "Futuro" {
                style dashed
                opacity 50
            }
        }
    }
}
