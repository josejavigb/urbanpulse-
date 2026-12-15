---
status: accepted
date: 2026-12-08
---

# Separar la auditoría y los datos externos en dos servicios, cada uno con su base de datos, y servir la web con nginx

Derivado del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (6.4, 7.1, 7.3, 7.6 y sección 8). Sustituye en parte a [0003](0003-monolito-modular-por-dominio.md): el monolito sigue organizado en módulos por dominio, pero deja de ser el único proceso.

## Contexto

- La segunda iteración pide dos servicios nuevos con **base de datos propia**: datos externos (F4, DD-002) y auditoría (F5, DD-003). Hoy todo vive en un monolito modular con una sola base de datos (ADR-0003, ADR-0005).
- El profesor validó el 1 de diciembre **un contenedor PostgreSQL por base de datos** (DD-001, sección 12).
- Atributos de calidad medibles (DD-001, sección 4):
  - **RQ-02:** con el servicio de auditoría parado, las peticiones de los usuarios siguen respondiendo 2xx, y al volver llegan todos los registros.
  - **RQ-03:** con el servicio de datos externos parado, crear una incidencia sigue respondiendo `201`.
- Restricciones: la solución más sencilla que cumpla (RC-01) y la entrega final a principios de enero (RC-02). Sin pasarela ni broker (N3).
- La web compilada necesita un servidor; hoy se sirve con `vite preview`, que según la documentación de Vite no es un servidor de producción.

## Opciones consideradas

**Qué se separa**

1. **Monolito para el núcleo más dos servicios** (datos externos y auditoría), cada uno con su base de datos en su propio contenedor.
2. Partir también el núcleo en un servicio por módulo. Mucho más trabajo y riesgo, sin requisito que lo pida.
3. Dos servicios con un esquema propio dentro de la misma instancia de PostgreSQL. Más barato, pero si cae la instancia caen todos, y el profesor pidió un contenedor por base de datos.

**Cómo llega el frontend a cada servicio (DD-001, 6.4)**

1. Cada servicio en su propia URL, con CORS en cada uno.
2. **Un solo origen con nginx en el contenedor del frontend**, que sirve la web y reparte por prefijo.
3. Seguir con el *proxy* de `vite preview`.
4. El monolito sirve la web y reenvía `/audit/api` a la auditoría. Si cae el monolito, cae también el panel de auditoría.

## Decisión

Opciones 1 y 2.

- **Procesos:** el monolito conserva `identity`, `incidents`, `lifecycle`, `search` y `urbancontext`, con las reglas de ADR-0003. Los servicios nuevos son proyectos Spring Boot independientes (Java 17, Spring Boot 4, su `pom.xml`, su `mvnw` y su `Dockerfile`) en `services/audit/` y `services/external-data/`.
- **Una base de datos por servicio:** `postgres` (monolito), `audit-db` y `external-data-db`, cada una en su contenedor, con su usuario, su contraseña y su propio Flyway (ADR-0005). Ningún servicio tiene credenciales de la base de otro, ni lee tablas ajenas.
- **Piezas comunes copiadas, no compartidas:** el manejador de ProblemDetail, el cursor de paginación y la verificación del token se copian en cada servicio, sin librería común. La geometría de ADR-0006 no se reimplementa: lo resuelve el DD-002 (su Q-3).
- **Convenciones de la API:** las de ADR-0008 en todos los servicios, cada uno con su OpenAPI y su prueba de contrato. Las rutas que solo llama otro servicio van bajo `/internal/v1/...` (ADR-0023).
- **Web con nginx:** el contenedor del frontend sirve la web compilada con nginx y reparte por prefijo: `/api` al monolito y `/audit/api` a la auditoría. El servicio de datos externos no tiene rutas públicas; si algún día las tiene, irán bajo `/external-data/api`. Sustituye a `vite preview` en el contenedor; `npm run dev` sigue igual para desarrollar.
- **Docker Compose:** `postgres` y `mailpit` siempre; `audit-db`, `external-data-db`, `backend`, `audit-service`, `external-data-service` y `frontend` con el perfil `app`; Prometheus y Grafana con `observability` (DD-007). Cada contenedor expone `/actuator/health` y Compose arranca los servicios cuando su base de datos está sana.
- **CI:** cada proyecto ejecuta sus tests solo si cambian sus ficheros.
- **Transición:** mientras dure, `urbanpulse.audit.mode` y `urbanpulse.context.mode` (`local` o `remote`) permiten volver al comportamiento de `v0.1.0` sin desplegar código nuevo.
- **De ADR-0003** se mantiene todo lo que organiza el monolito (módulos, API pública en el paquete raíz y `ModularityTests`). Solo deja de valer que todo el backend sea un único proceso con una sola base de datos.

## Consecuencias

- (+) Cumple el enunciado sin partir lo que ya funciona.
- (+) Si cae una base de datos o un servicio, los demás siguen.
- (+) Un solo origen: sin CORS, y el frontend no sabe cuántos servicios hay. La misma imagen sirve en local y en AWS.
- (−) Tres proyectos que construir, probar y desplegar, y tres contenedores de base de datos (más coste en AWS, Q-5).
- (−) Piezas copiadas que pueden divergir (R-3): lo frenan la prueba de contrato de cada servicio y la revisión cruzada.
- (−) Una configuración de nginx que mantener.
- Criterio para revisar la decisión: si al desplegar en AWS el coste de una instancia de base de datos por servicio no cabe en la cuenta (Q-5), se propone otro ADR con la medición del coste.

## Verificación

- **RQ-02 y RQ-03:** las pruebas del DD-001 (sección 10), con `docker compose stop` de cada servicio: las peticiones de los usuarios siguen respondiendo y lo pendiente llega al volver.
- **Independencia de datos:** cada servicio arranca con solo la URL y las credenciales de su base de datos; ninguna configuración contiene las de otra.
- **nginx:** con `docker compose --profile app up`, `/api/v1/categories` responde desde el monolito y `/audit/api/...` desde la auditoría, sin CORS.
- **C4:** los contenedores nuevos están en `workspace.dsl`, con el tag `Futuro` hasta que existan.
