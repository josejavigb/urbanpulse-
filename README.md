# UrbanPulse

[![CI](https://github.com/josejavigb/urbanpulse-/actions/workflows/ci.yml/badge.svg?branch=develop)](https://github.com/josejavigb/urbanpulse-/actions/workflows/ci.yml)

**Plataforma de gestión de incidencias urbanas de Málaga.** La ciudadanía comunica desde el móvil los problemas que ve en la calle (una farola apagada, un bache, un contenedor desbordado), con su ubicación y fotos, y sigue cómo se resuelven. El personal municipal las valida, las prioriza, las asigna al departamento que toca y documenta la resolución. Cada incidencia se enriquece con el contexto urbano de los datos abiertos del Ayuntamiento: el barrio, el distrito y los activos urbanos cercanos.

Proyecto de la asignatura en la Universidad de Málaga, desarrollado por un equipo de 5 personas. Esta descripción parte de la **primera versión (`v0.1.0`)**: preliminar, móvil primero y centrada en el nivel urbano de Málaga. La segunda iteración, en curso, termina con la entrega final (`v1.0.0`).

## Características principales

| Para quién | Qué puede hacer | RF |
|---|---|---|
| Ciudadanía | Crear una cuenta y entrar | RF01 |
| | Comunicar una incidencia con título, descripción, categoría y posición (GPS o marcada en el mapa) | RF03, RF04 |
| | Adjuntar fotos o vídeos (JPG, PNG o MP4, hasta 20 MB) | RF05 |
| | Consultar sus incidencias, su estado y su historial, comentar y reabrir una resuelta que sigue igual | RF06, RF12, RF13 |
| | Recibir avisos en la app y, si lo activa, también por correo | RF14 |
| Operador | Validar, rechazar o pedir más información, siempre con motivo | RF09 |
| | Fijar la prioridad con su justificación | RF10 |
| | Asignar la incidencia a un departamento | RF11 |
| | Ver el contexto urbano de una incidencia: barrio, distrito y activos cercanos | RF21, RF22, RF24 |
| Personal | Buscar y filtrar en su bandeja por estado, categoría, fecha, prioridad, distrito y departamento | RF07 |
| Técnico | Empezar y resolver las incidencias asignadas, con comentarios y evidencias | RF12, RF13 |
| Administración | Gestionar categorías y departamentos, y consultar el registro de auditoría con quién hizo cada cambio, desde sus propias pantallas | RF02, RF18 |
| Todos | Permisos según el rol (ciudadano, operador, técnico y administrador) | RF02 |

**Además:**
- **Ciclo de vida controlado:** solo se permiten las transiciones válidas, cada cambio queda en el historial y en la auditoría, y las incidencias resueltas se cierran solas si nadie las reabre en un plazo (RF12, RF18).
- **Posibles duplicados:** al crear una incidencia, el sistema propone las incidencias abiertas de la misma categoría a menos de 100 m y de los últimos 30 días. El operador las confirma o las descarta desde la API (RF16).
- **Degradación controlada:** si los datos abiertos no responden, la incidencia se crea igual y el contexto se calcula después (RF26).
- **Datos externos:** solo los catálogos municipales de Málaga, sin otros servicios (RF23).

**Para la siguiente versión:** el mapa de incidencias (RF08), las estadísticas (RF15), la pantalla de duplicados y la similitud por texto (RF16) y el análisis por zona (RF17).

**Fuera de la `v0.1.0`:** la meteorología, la dirección normalizada, la similitud por texto, los informes exportables y cualquier predicción o modelo. La entrega final (`v1.0.0`) cubre los 26 RF: RF04, RF16, RF19 y la meteorología entran en ella, y RF20, RF25 y el RAG están pendientes de decidir con el profesor (`docs/reparto.md`).

## Tecnologías

| Tecnología | Para qué |
|---|---|
| **Java 17 + Spring Boot 4** | Backend: API REST, reglas de negocio, máquina de estados y tareas programadas |
| **Spring Modulith** | Separar el backend en módulos por dominio (uno por bloque del equipo), comprobar sus fronteras en cada build y comunicarlos con eventos que no se pierden |
| **PostgreSQL 16 + Flyway** | Base de datos, con el esquema versionado en migraciones |
| **JWT (`jjwt`) + BCrypt** | Autenticación sin estado y contraseñas cifradas, sin el framework completo de Spring Security |
| **Spring Mail + Mailpit** | Notificaciones por correo, con un servidor de pruebas en local que no envía nada real |
| **springdoc-openapi** | Documentación de la API (Swagger UI) y el contrato que comprueban los tests y del que el frontend genera sus tipos |
| **React 19 + TypeScript + Vite** | Aplicación web mobile-first para todos los roles |
| **React Router** | Navegación entre pantallas según el rol |
| **Leaflet + OpenStreetMap** | Mapas para marcar la posición de una incidencia y ver su contexto |
| **JUnit 5, Testcontainers, Vitest, Testing Library y MSW** | Tests del backend contra un PostgreSQL real, y del frontend con la API simulada |
| **Docker Compose** | PostgreSQL y Mailpit en local, y opcionalmente toda la aplicación |
| **GitHub Actions** | Integración continua: tests del backend y lint, build y tests del frontend en cada PR |
| **Structurizr (C4) y ADR** | Arquitectura como código y registro de las decisiones |

## Arrancar en local

Con Java 17, Docker y Node 22:

```bash
docker compose up -d                                      # PostgreSQL y Mailpit
export JWT_SECRET="$(openssl rand -base64 48)"            # secreto de los tokens
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # backend, con usuarios de ejemplo
cd frontend && npm ci && npm run dev                      # aplicación web, en otra terminal
```

Abre http://localhost:5173 y entra, por ejemplo, con `ciudadano@urbanpulse.dev` u `operador@urbanpulse.dev` y la contraseña `urbanpulse-dev`. La API está en http://localhost:8080/swagger-ui.html.

Sin Java ni Node, toda la aplicación también se puede levantar en Docker con `docker compose --profile app up -d --build` y un `.env` con `JWT_SECRET`, como se explica en [docs/development.md](docs/development.md#toda-la-aplicación-con-docker).

Los pasos completos, con Windows y PowerShell, y cómo llenar la aplicación con datos de demostración, están en [docs/development.md](docs/development.md).

## Documentación

| Documento | Qué contiene |
|---|---|
| [CONTRIBUTING.md](CONTRIBUTING.md) | Cómo trabajamos: issues, spec → plan → build → test, ramas, commits, PR y revisiones |
| [docs/architecture.md](docs/architecture.md) | Arquitectura: contenedores, módulos, eventos, datos, seguridad, frontend y atributos de calidad |
| [docs/development.md](docs/development.md) | Preparar el entorno, arrancar, usuarios de ejemplo, tests y problemas frecuentes |
| [docs/deployment.md](docs/deployment.md) | Construir, configurar y desplegar, e integración continua |
| [docs/architecture/adrs/](docs/architecture/adrs/README.md) | Decisiones de arquitectura (ADR) |
| [docs/architecture/workspace.dsl](docs/architecture/README.md) | Modelo C4 en Structurizr |
| [docs/specs/](docs/specs/README.md) | Spec y plan de cada funcionalidad, por módulo |
| [docs/design-docs/](docs/design-docs/README.md) | Design Docs de la segunda iteración: plantilla, reparto y calendario |
| [docs/reparto.md](docs/reparto.md) | Reparto del trabajo y prioridades de la segunda iteración |
| [docs/rf.md](docs/rf.md) | Los 26 requisitos funcionales del proyecto |
| [docs/api/](docs/api/README.md) | Contrato OpenAPI de la API |
| [frontend/README.md](frontend/README.md) | El cliente web: estructura y cómo montar una pantalla |
| [docs/frontend/guia-visual/](docs/frontend/guia-visual/README.md) | Guía visual y maquetas |
| [CHANGELOG.md](CHANGELOG.md) | Cambios de cada versión |
| [AGENTS.md](AGENTS.md) | Reglas del proyecto para los asistentes de IA |

## Equipo

| Bloque | Módulo | Responsabilidad |
|---|---|---|
| P1 | `identity`, `shared` | Usuarios, roles, seguridad, catálogos, auditoría, base del frontend e integración continua |
| P2 | `incidents` | Incidencias, adjuntos y comentarios |
| P3 | `lifecycle` | Ciclo de vida, asignación, prioridad y notificaciones |
| P4 | `search` | Búsqueda, mapa, duplicados y estadísticas |
| P5 | `urbancontext` | Contexto urbano y datos abiertos de Málaga |
