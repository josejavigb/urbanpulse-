<p align="center">
  <img src="frontend/src/ui/brand-mark.svg" width="88" alt="Logo de UrbanPulse">
</p>

<h1 align="center">UrbanPulse</h1>

<p align="center">
  <b>Las incidencias de la calle en Málaga, desde que un vecino las ve hasta que se resuelven.</b>
</p>

<p align="center">
  <a href="https://github.com/josejavigb/urbanpulse-/actions/workflows/ci.yml"><img src="https://github.com/josejavigb/urbanpulse-/actions/workflows/ci.yml/badge.svg?branch=develop" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/licencia-MIT-blue" alt="Licencia MIT"></a>
</p>

La ciudadanía comunica desde el móvil lo que ve en la calle (una farola apagada, un bache, un contenedor desbordado), con su ubicación y fotos, y sigue cómo se resuelve. El personal municipal valida cada aviso, lo prioriza, lo asigna a quien toca y documenta la solución, con el contexto del barrio que dan los datos abiertos del Ayuntamiento.

Proyecto académico de la asignatura *Desarrollo Software en Plataforma en la Nube* (Universidad de Málaga), hecho por un equipo de cinco personas.

## Qué hace

| Rol | Qué puede hacer |
|---|---|
| **Ciudadano** | Comunicar una incidencia con GPS o marcándola en el mapa, con fotos JPEG o PNG y vídeos MP4. Seguir su estado, comentar y reabrirla, o confirmar que está resuelta. Recibir avisos en la app y, si quiere, por correo. |
| **Operador** | Trabajar desde una bandeja con filtros o desde el mapa. Validar, rechazar o pedir más información; fijar la prioridad (con una sugerencia por categoría); asignar a un departamento, a un técnico o a un equipo, y reasignar aunque esté en curso. Revisar posibles duplicados. |
| **Técnico** | Empezar y resolver lo que tiene asignado, con comentarios y evidencias. |
| **Administrador** | Gestionar categorías, departamentos, equipos y cuentas del personal; fijar por categoría el plazo de cierre automático y la prioridad sugerida; consultar la auditoría. |
| **Auditor** | Consultar el registro de auditoría, solo lectura. |

**Por debajo:**
- **Ciclo de vida controlado:** solo se permiten las transiciones válidas, y cada cambio queda en el historial y en la auditoría. Las resueltas se cierran solas tras su plazo, con un aviso antes.
- **Contexto urbano:** barrio, distrito y activos cercanos (paradas de la EMT) de cada incidencia. La incidencia nunca espera al contexto; si faltan los catálogos, queda marcado como degradado o no disponible.
- **Nada se pierde:** los módulos se avisan con eventos guardados en la base de datos: si algo falla, quedan pendientes y se reenvían al reiniciar. Los consumidores de eventos y los avisos toleran el reenvío sin duplicar.
- **Privacidad:** las fotos JPEG y PNG se guardan sin metadatos de ubicación.
- **Medido:** métricas en Prometheus y Grafana, un kit de pruebas de carga con k6 y datos de volumen de hasta un millón de incidencias para medir las consultas.

## Estado

- **`v0.1.0` (noviembre de 2026):** la primera versión, preliminar y pensada para el móvil, con el ciclo completo de una incidencia.
- **`v1.0.0`:** la entrega final, en desarrollo en la rama `develop`. Añade los dos servicios, la meteorología y los [requisitos](docs/rf.md) que faltan, según el [reparto del trabajo](docs/reparto.md).
- **Despliegue en AWS:** previsto para la entrega final; todavía no está hecho.

## Arquitectura

```mermaid
flowchart LR
    U(["Ciudadanía y personal<br/>móvil o escritorio"]) --> WEB["Aplicación web<br/>(React)"]
    WEB --> B
    U -.-> NG["nginx<br/>web + reparto por ruta"]
    NG -.-> WEB
    NG -.-> B
    NG -.-> AU
    subgraph B["Monolito modular · Spring Boot"]
        direction TB
        I["identity<br/>usuarios, roles, auditoría"]
        N["incidents<br/>incidencias y adjuntos"]
        L["lifecycle<br/>estados, asignación, avisos"]
        S["search<br/>bandeja, mapa, duplicados"]
        C["urbancontext<br/>contexto urbano"]
    end
    B --> DB[("PostgreSQL")]
    B --> MAIL["Correo (SMTP)"]
    C --> OD["Datos abiertos<br/>Ayuntamiento de Málaga"]
    OBS["Prometheus + Grafana"] --> B
    B -- "eventos por HTTP<br/>(outbox)" --> AU["Servicio de auditoría"]
    AU --> ADB[("PostgreSQL<br/>auditoría")]
    B -. HTTP .-> EX["Servicio de datos externos"]
    EX -.-> EDB[("PostgreSQL<br/>datos externos")]
    EX -.-> OD
    EX -.-> AEMET["AEMET<br/>meteorología"]
    classDef futuro stroke-dasharray: 6 4
    class NG,EX,EDB,AEMET futuro
```

<sub>En línea discontinua, lo que se está construyendo para la entrega final.</sub>

El núcleo es un **monolito modular**: cada módulo es dueño de sus datos y solo habla con los demás a través de su servicio público o de eventos, y [Spring Modulith](https://spring.io/projects/spring-modulith) comprueba esas fronteras en cada build ([ADR-0003](docs/architecture/adrs/README.md)). Aparte van **dos servicios independientes**, cada uno con su propia base de datos: el de auditoría, que ya está, y el de datos externos, que falta. El monolito les manda los eventos por HTTP con el patrón *Transactional Outbox* (hoy, solo a auditoría): si un servicio cae, los eventos quedan guardados y se envían cuando vuelve, sin parar a los usuarios ([ADR-0022 y ADR-0023](docs/architecture/adrs/README.md)). Más detalle en [docs/architecture.md](docs/architecture.md).

## Tecnologías

<table>
  <tr>
    <td><b>Backend</b></td>
    <td>
      <img src="https://img.shields.io/badge/Java_17-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17">
      <img src="https://img.shields.io/badge/Spring_Boot_4-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 4">
      <img src="https://img.shields.io/badge/Spring_Modulith-6DB33F?style=for-the-badge&logo=spring&logoColor=white" alt="Spring Modulith">
      <img src="https://img.shields.io/badge/JWT-000000?style=for-the-badge&logo=jsonwebtokens&logoColor=white" alt="JWT">
      <img src="https://img.shields.io/badge/Spring_Mail-6DB33F?style=for-the-badge&logo=spring&logoColor=white" alt="Spring Mail">
    </td>
  </tr>
  <tr>
    <td><b>Datos</b></td>
    <td>
      <img src="https://img.shields.io/badge/PostgreSQL_16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL 16">
      <img src="https://img.shields.io/badge/Flyway-CC0200?style=for-the-badge&logo=flyway&logoColor=white" alt="Flyway">
    </td>
  </tr>
  <tr>
    <td><b>Frontend</b></td>
    <td>
      <img src="https://img.shields.io/badge/React_19-20232A?style=for-the-badge&logo=react&logoColor=61DAFB" alt="React 19">
      <img src="https://img.shields.io/badge/TypeScript-3178C6?style=for-the-badge&logo=typescript&logoColor=white" alt="TypeScript">
      <img src="https://img.shields.io/badge/Vite-646CFF?style=for-the-badge&logo=vite&logoColor=white" alt="Vite">
      <img src="https://img.shields.io/badge/React_Router-CA4245?style=for-the-badge&logo=reactrouter&logoColor=white" alt="React Router">
      <img src="https://img.shields.io/badge/Leaflet-199900?style=for-the-badge&logo=leaflet&logoColor=white" alt="Leaflet">
    </td>
  </tr>
  <tr>
    <td><b>API</b></td>
    <td>
      <img src="https://img.shields.io/badge/OpenAPI-6BA539?style=for-the-badge&logo=openapiinitiative&logoColor=white" alt="OpenAPI">
      <img src="https://img.shields.io/badge/Swagger_UI-85EA2D?style=for-the-badge&logo=swagger&logoColor=black" alt="Swagger UI">
    </td>
  </tr>
  <tr>
    <td><b>Pruebas</b></td>
    <td>
      <img src="https://img.shields.io/badge/JUnit_6-25A162?style=for-the-badge&logo=junit5&logoColor=white" alt="JUnit 6">
      <img src="https://img.shields.io/badge/Testcontainers-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Testcontainers">
      <img src="https://img.shields.io/badge/Vitest-6E9F18?style=for-the-badge&logo=vitest&logoColor=white" alt="Vitest">
      <img src="https://img.shields.io/badge/Testing_Library-E33332?style=for-the-badge&logo=testinglibrary&logoColor=white" alt="Testing Library">
      <img src="https://img.shields.io/badge/MSW-FF6A33?style=for-the-badge&logo=mockserviceworker&logoColor=white" alt="MSW">
      <img src="https://img.shields.io/badge/oxlint-30363D?style=for-the-badge&logo=oxc&logoColor=white" alt="oxlint">
      <img src="https://img.shields.io/badge/k6-7D64FF?style=for-the-badge&logo=k6&logoColor=white" alt="k6">
    </td>
  </tr>
  <tr>
    <td><b>Operación</b></td>
    <td>
      <img src="https://img.shields.io/badge/Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Docker Compose">
      <img src="https://img.shields.io/badge/Mailpit-00A37A?style=for-the-badge" alt="Mailpit">
      <img src="https://img.shields.io/badge/GitHub_Actions-2088FF?style=for-the-badge&logo=githubactions&logoColor=white" alt="GitHub Actions">
      <img src="https://img.shields.io/badge/Micrometer-1B6E8C?style=for-the-badge" alt="Micrometer">
      <img src="https://img.shields.io/badge/Prometheus-E6522C?style=for-the-badge&logo=prometheus&logoColor=white" alt="Prometheus">
      <img src="https://img.shields.io/badge/Grafana-F46800?style=for-the-badge&logo=grafana&logoColor=white" alt="Grafana">
    </td>
  </tr>
</table>

## Arrancar en local

Necesitas Java 17, Docker y Node 22.22 o superior.

```bash
docker compose up -d                                      # PostgreSQL y Mailpit
set -a; eval "$(node scripts/jwt-keys.mjs)"; set +a       # claves de los tokens (RS256)
export URBANPULSE_CONTEXT_IMPORT_ENABLED=true             # descarga barrios, distritos y paradas
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # backend, con usuarios de ejemplo
cd frontend && npm ci && npm run dev                      # aplicación web, en otra terminal
```

Abre http://localhost:5173. El perfil `dev` crea un usuario de ejemplo por rol (`ciudadano@`, `operador@`, `tecnico@`, `admin@` y `auditor@urbanpulse.dev`), todos con la contraseña `urbanpulse-dev`, solo en tu base de datos local. La API se explora en http://localhost:8080/swagger-ui.html.

Sin `URBANPULSE_CONTEXT_IMPORT_ENABLED=true` no hay barrios, distritos ni paradas: la descarga está desactivada por defecto. El contexto se calcula al crear cada incidencia, así que espera a que termine la importación (alrededor de un minuto) antes de crear la primera.

También puedes levantar la aplicación entera en Docker, sin Java, con las claves de los tokens en un fichero `.env` (`node scripts/jwt-keys.mjs >> .env`, o con `openssl` como explica [docs/development.md](docs/development.md#2-claves-de-los-tokens)) y con la clave del servicio de auditoría, `AUDIT_SERVICE_KEY`, que [se crea así](docs/development.md#toda-la-aplicación-con-docker):

```bash
docker compose --profile app up -d --build
```

Los pasos en Windows y los datos de demostración: [docs/development.md](docs/development.md).

## Documentación

<table>
  <tr>
    <td width="33%" valign="top">🏛️ <a href="docs/architecture.md"><b>Arquitectura</b></a><br><sub>Contenedores, módulos, eventos, datos, seguridad y atributos de calidad</sub></td>
    <td width="33%" valign="top">🧭 <a href="docs/architecture/adrs/README.md"><b>Decisiones (ADR)</b></a><br><sub>Por qué está hecho así, decisión a decisión</sub></td>
    <td width="33%" valign="top">📐 <a href="docs/design-docs/README.md"><b>Design Docs</b></a><br><sub>El diseño de la segunda iteración</sub></td>
  </tr>
  <tr>
    <td valign="top">📋 <a href="docs/specs/README.md"><b>Specs</b></a><br><sub>Spec y plan de cada funcionalidad, por módulo</sub></td>
    <td valign="top">🔌 <a href="docs/api/README.md"><b>API</b></a><br><sub>El contrato OpenAPI</sub></td>
    <td valign="top">🛠️ <a href="docs/development.md"><b>Entorno y tests</b></a><br><sub>Preparar el entorno, arrancar y probar</sub></td>
  </tr>
  <tr>
    <td valign="top">🚀 <a href="docs/deployment.md"><b>Despliegue</b></a><br><sub>Construir, configurar y la integración continua</sub></td>
    <td valign="top">🤝 <a href="CONTRIBUTING.md"><b>Cómo trabajamos</b></a><br><sub>Issues, spec → plan → build → test, ramas y revisiones</sub></td>
    <td valign="top">📝 <a href="CHANGELOG.md"><b>CHANGELOG</b></a><br><sub>Los cambios de cada versión</sub></td>
  </tr>
  <tr>
    <td valign="top">✅ <a href="docs/rf.md"><b>Requisitos</b></a><br><sub>Los 26 requisitos funcionales del proyecto</sub></td>
    <td valign="top">🎨 <a href="docs/frontend/guia-visual/README.md"><b>Guía visual</b></a><br><sub>Colores, componentes y maquetas de la aplicación web</sub></td>
    <td></td>
  </tr>
</table>

## Equipo

Cada persona es dueña de un módulo. Incluye lo que está en curso para la entrega final ([reparto completo](docs/reparto.md)).

<div align="center">
<table>
  <tr>
    <td align="center" valign="top" width="20%">
      <a href="https://github.com/IgnacioUMA"><img src="https://github.com/IgnacioUMA.png?size=120" width="80" alt=""><br><b>@IgnacioUMA</b></a><br>
      <sub><b>P1 · identity, shared</b><br>Usuarios, roles, seguridad, catálogos, auditoría, base del frontend, CI, observabilidad, resiliencia común, kit de k6 y despliegue en AWS</sub>
    </td>
    <td align="center" valign="top" width="20%">
      <a href="https://github.com/fernan92005"><img src="https://github.com/fernan92005.png?size=120" width="80" alt=""><br><b>@fernan92005</b></a><br>
      <sub><b>P2 · incidents</b><br>Incidencias, adjuntos y comentarios, incidencias normalizadas (varios reportes en una) e imágenes en un servicio externo</sub>
    </td>
    <td align="center" valign="top" width="20%">
      <a href="https://github.com/josejavigb"><img src="https://github.com/josejavigb.png?size=120" width="80" alt=""><br><b>@josejavigb</b></a><br>
      <sub><b>P3 · lifecycle</b><br>Ciclo de vida, asignación, prioridad, notificaciones, servicio de auditoría con su panel de análisis y carga de datos por SQL</sub>
    </td>
    <td align="center" valign="top" width="20%">
      <a href="https://github.com/Javier-Hernando"><img src="https://github.com/Javier-Hernando.png?size=120" width="80" alt=""><br><b>@Javier-Hernando</b></a><br>
      <sub><b>P4 · search</b><br>Búsqueda, mapa, duplicados, estadísticas y panel de operación</sub>
    </td>
    <td align="center" valign="top" width="20%">
      <a href="https://github.com/juanjosolerg"><img src="https://github.com/juanjosolerg.png?size=120" width="80" alt=""><br><b>@juanjosolerg</b></a><br>
      <sub><b>P5 · urbancontext</b><br>Contexto urbano, datos abiertos de Málaga, servicio de datos externos con la AEMET y prueba de capacidad</sub>
    </td>
  </tr>
</table>
</div>

Es un proyecto académico: no aceptamos contribuciones externas. Para fallos de seguridad, ver [SECURITY.md](SECURITY.md).

## Datos y atribuciones

Proyecto sin relación oficial con el Ayuntamiento de Málaga ni con la EMT.

- **Datos abiertos del Ayuntamiento de Málaga** (barrios, distritos y paradas de la EMT), con licencia CC BY 4.0. La aplicación los descarga; este repositorio no incluye sus ficheros. [Fuentes](docs/specs/urbancontext/fuentes-municipales.md).
- **Mapa base:** © colaboradores de [OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL).
- **Ortofoto:** PNOA © [Instituto Geográfico Nacional](https://www.ign.es).
- **Tipografía:** [Inter](https://rsms.me/inter/) (SIL Open Font License).

## Licencia

[MIT](LICENSE) © Equipo UrbanPulse.

El código propio se publica con licencia MIT. Las dependencias de terceros mantienen sus licencias; en particular, React Leaflet usa la Hippocratic License 2.1.

La plantilla de los Design Docs (`docs/design-docs/plantilla.md`) y el enunciado de los requisitos (`docs/rf.md`) son material docente de la asignatura: se incluyen como referencia y no se relicencian bajo MIT.
