# Spec 004: Módulo de Búsqueda y Detección de Incidencias Duplicadas (`search`)

## Contexto y Requisitos
Este módulo proporciona capacidades de búsqueda, filtrado territorial y análisis de duplicados para las incidencias de UrbanPulse (Ayuntamiento de Málaga).

### Requisitos Funcionales Cubiertos:
- **RF07 (Búsqueda y Filtros):** Filtrado por estado, categoría, fecha, prioridad, distrito y departamento.
- **RF08 (Mapa / Filtro Territorial):** Búsqueda basada en criterios geográficos.
- **RF15 (Estadísticas):** Indicadores agregados por categoría, distrito y estado.
- **RF16 (Duplicados):** Sugerencia de incidencias candidatas a duplicadas por proximidad, tiempo y semántica.
- **RF17 (Análisis zonal):** Consulta agregada por zona y periodo.

---

## Diseño del Módulo (`com.urbanpulse.backend.search`)

### Entidad Principal (`DuplicateCandidate.java`)
- `id` (UUID): Identificador único del candidato a duplicado.
- `originalIncidentId` (Long): ID de la incidencia principal/original.
- `duplicateIncidentId` (Long): ID de la incidencia candidata a duplicada.
- `similarityScore` (Double): Puntuación de similitud (0.0 a 1.0).
- `status` (`CandidateStatus`): Estado de la propuesta (`PENDING`, `CONFIRMED`, `REJECTED`).
- `createdAt` (Instant): Fecha/hora de detección.
- `decisionReason` (String, opcional): Razón de confirmar o rechazar, con un máximo de 500 caracteres.

### API Endpoints (`SearchController.java`)
- `GET /api/v1/search/incidents`: Búsqueda avanzada y filtros (RF07, RF08).
- `GET /api/v1/search/duplicates/{incidentId}`: Obtener candidatos a duplicados para una incidencia (RF16).
- `POST /api/v1/search/duplicates/{id}:confirm`: Confirmar un candidato pendiente; cuerpo con `reason` opcional.
- `POST /api/v1/search/duplicates/{id}:reject`: Rechazar un candidato pendiente; cuerpo con `reason` opcional.
- `GET /api/v1/search/analytics/zone`: Obtener estadísticas agregadas por zona/periodo (RF15, RF17).

Las respuestas de los endpoints de duplicados usan DTOs, no entidades JPA. Solo se permite decidir un candidato que siga en estado `PENDING`; una segunda decisión devuelve 409. Los endpoints conservan temporalmente el acceso actual sin control de rol.