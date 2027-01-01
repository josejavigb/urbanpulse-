# UrbanPulse · Segunda iteración: Design Docs

Fecha: 2026-11-18 · Punto de partida: `v0.1.0` · Plantilla: `docs/design-docs/plantilla.md` (la que nos ha dado el profesor) · Última revisión: 2027-01-01

## Para qué sirve este documento

El profesor pide que **las propuestas de diseño de la segunda iteración se plasmen en documentos de diseño y que él las valide antes de implementarlas**. Este documento reparte esos Design Docs (DD) entre los cinco y, para cada uno, dice qué tiene que dejar decidido. No los escribe: cada responsable investiga y decide en el suyo.

## Reglas comunes (del temario)

- **Un DD por cambio importante,** en `docs/design-docs/DD-NNN-<slug>.md`, siguiendo la plantilla. La extensión tiene que ser proporcional al riesgo: el DD-005 puede ocupar una página, y el DD-001 bastante más.
- **Solo decisiones de alto coste de error:** arquitectura, datos, contratos entre servicios, seguridad. Los detalles de pantalla o los nombres de clases no van en un DD.
- **Separar hechos verificados, propuestas y preguntas abiertas.** Los umbrales (SLO) se proponen, no se dan como hechos, salvo que vengan del enunciado o de una medición.
- **Siempre al menos dos alternativas** comparadas (sección 6), aunque la elección parezca obvia.
- **Enlaces en los dos sentidos:** cada DD lista los ADR que salen de él (sección 8, "¿Requiere ADR?", y sección 12), y cada ADR nuevo enlaza al DD que lo originó.
- **Estados:** Borrador → En revisión (revisión cruzada del equipo, y después la validación del profesor) → Aceptado (cuando, ya validado, se escriben sus ADR derivados). Nadie marca "Aceptado" sin esa validación. La validación se hizo el 1 de diciembre. El DD-004 y el DD-005 están "Aceptado", con sus ADR aceptados; los demás siguen "En revisión" a la espera de los suyos.
- **Las preguntas que surjan en la revisión** van a la sección 11. Cuando se deciden, pasan a la sección 12 con la decisión tomada.
- Cada DD va en **su propia PR, con su issue**, como siempre. La revisión de la PR es la revisión del equipo.

## Reparto

| DD | Título | Responsable | Revisores | Depende de |
|---|---|---|---|---|
| DD-001 | Arquitectura de la segunda iteración: servicios, comunicación, identificadores y resiliencia | Nacho (coordina; escriben todos su parte) | Todos | — |
| DD-002 | Servicio de datos externos: contexto urbano y meteorología | Juanjo | Fernando, Nacho | DD-001 |
| DD-003 | Servicio de auditoría y rol de auditor | José | Nacho, Javi | DD-001 |
| DD-004 | Incidencias normalizadas: varios reportes, una incidencia | Fernando | Javi, José | DD-001 |
| DD-005 | Imágenes en un servicio externo | Fernando | Nacho, Juanjo | DD-001 |
| DD-006 | Panel de operación: mapa, indicadores y filtros | Javi | Juanjo, Fernando | DD-001, DD-004 |
| DD-007 | Observabilidad, SLI y SLO | Nacho | José, Juanjo | DD-001 |

**El DD-001 va primero:** fija lo que los demás dan por supuesto (cómo hablan los servicios, el UUID, la autenticación entre servicios y la resiliencia común). Los demás pueden empezar en paralelo por las secciones 2 a 6, que no dependen de él.

---

## DD-001 · Arquitectura de la segunda iteración

**Responsable:** Nacho, con una sección escrita por cada dueño de servicio. **Revisores:** todos.

**Objetivo (una frase).** Pasar del monolito modular a un monolito con dos servicios independientes (datos externos y auditoría), cada uno con su base de datos, sin perder la trazabilidad de la incidencia ni la disponibilidad del alta.

**Qué tiene que dejar decidido, por secciones de la plantilla**

- **§2 Contexto verificable:** el monolito modular actual (ADR-0003); los eventos en proceso con el registro JDBC de Spring Modulith (ADR-0004); la auditoría dentro de `identity` (spec `identity/008`); el contexto urbano dentro de `urbancontext`; el id numérico (`Long`) de la incidencia en la base de datos, la API y el frontend.
- **§3 No objetivos (propuesta):** no partir todo el monolito. El despliegue en AWS se hace al final, para no gastar el periodo gratuito antes de tiempo, pero el diseño no debe impedirlo (configuración por variables de entorno, servicios en contenedores).
- **§4 Drivers:**
  - RF-01: servicios de datos externos y de auditoría con base de datos propia;
  - RQ-01: el UUID de la incidencia es la clave de trazabilidad entre servicios;
  - RQ-02: estrategias de fiabilidad y resiliencia si cae un servicio o una fuente externa;
  - RQ-03: paginación en toda lectura masiva;
  - RC-01: solución más sencilla que cumpla los atributos de calidad (enunciado).
- **§6 Alternativas mínimas a comparar:**
  - comunicación entre el monolito y los servicios:
    - (A) HTTP síncrono con tiempos de espera, lo que planteó el profesor;
    - (B) eventos con un broker (RabbitMQ u otro). Se compara y se justifica por qué se descarta, o en qué caso se reconsideraría;
    - (C) HTTP más el patrón *outbox* sobre el registro de eventos que ya tenemos, para que un servicio caído reciba después lo que se perdió (importante para la auditoría, que no puede perder registros). **Es la elegida:** validada el 1 de diciembre (HTTP con *outbox*, sin broker);
  - autenticación entre servicios:
    - (A) cada servicio valida el JWT con el secreto compartido;
    - (B) una pasarela (*gateway*) delante.
- **§7.2 Contratos:** el formato común de los eventos que salen del monolito (qué ocurrió, el UUID de la incidencia, el actor, el instante y la versión), y cómo se documenta (OpenAPI).
- **§7.3 Datos:**
  - cómo se introduce el UUID: columna nueva sin cambiar todavía el id interno, o cambiar el id;
  - cómo convive con las URL actuales (`/incidents/{id}`);
  - una base de datos por servicio, cada una en su propio contenedor PostgreSQL.
- **§7.4 Resiliencia común:** tiempos de espera, reintentos con límite, *circuit breaker* (por ejemplo Resilience4j) y qué degrada en cada caso. Cada servicio la concreta en su DD.
- **§7.6 Despliegue:** cómo queda Docker Compose con varios servicios y varias bases de datos, y qué ve cada contenedor.
- **§8 ADR previstos:**
  - sustituir en parte el ADR-0003 (de monolito modular a monolito más servicios);
  - comunicación entre servicios;
  - UUID de la incidencia;
  - resiliencia;
  - revisar el ADR-0004 si cambian los eventos.
- **§11:** la comunicación por HTTP con *outbox* quedó validada por el profesor el 1 de diciembre.

---

## DD-002 · Servicio de datos externos

**Responsable:** Juanjo. **Revisores:** Fernando (las incidencias son la fuente de los eventos) y Nacho.

**Objetivo.** Un servicio con su propia base de datos que extrae, normaliza y refresca los datos abiertos de Málaga y la meteorología de la AEMET, y los usa para dar contexto a cada incidencia.

**Qué tiene que dejar decidido**

- **§2 Contexto verificable:**
  - el módulo `urbancontext`: importación diaria con caducidad de 2 días;
  - los formatos reales y el certificado de la FNMT (PR #170);
  - el contexto como "foto" que se calcula al crear la incidencia;
  - las deudas D-UC4 (fechas de observación) y D-UC5 (sin contexto retroactivo).
- **§3 Objetivos:** qué datos del open data se usan y por qué (el profesor pide elegirlos); la meteorología de la AEMET; el refresco periódico. **No objetivos (propuesta):** predicciones o modelos (RF20, RF25) (fuera de alcance, AGENTS.md).
- **§4 Drivers:**
  - RF23 (contexto externo), RF21, RF22 y RF24;
  - RF26 (degradación controlada: el alta no puede depender de este servicio);
  - RC: la clave de la API de la AEMET, solo en variables de entorno.
- **§6 Alternativas:**
  - extraer el módulo actual o reescribirlo;
  - cuándo se calcula el contexto: al recibir el evento de alta, o consultado bajo demanda desde el detalle;
  - qué meteorología: la observación actual de la estación más cercana o la predicción por municipio. La AEMET tiene límites de uso.
- **§7.3 Datos:** qué tablas se mueven del monolito a la base de datos nueva y cómo se migran los datos existentes; la retención de las observaciones meteorológicas.
- **§7.4 Resiliencia:**
  - si la AEMET o el Ayuntamiento no responden: último dato válido y marca de "degradado", como hoy;
  - si cae el propio servicio: qué ve el operador en el detalle.
- **§10 Verificación:** fallo inyectado (la fuente caída) con una incidencia creada con éxito; tiempos de refresco.
- **§8 ADR previstos:** la AEMET como fuente; la base de datos propia del servicio; revisar el ADR-0006 si la geometría se mueve al servicio.

---

## DD-003 · Servicio de auditoría

**Responsable:** José. **Revisores:** Nacho (la auditoría actual y los roles son de `identity`) y Javi (paneles).

**Objetivo.** Un servicio con su propia base de datos que recoge todos los estados y cambios de cada incidencia (quién, qué y cuándo), con un panel de análisis para auditores y administradores.

**Qué tiene que dejar decidido**

- **§2 Contexto verificable:**
  - `shared.AuditableAction` y la tabla `audit_logs` en `identity`, de solo añadir;
  - la pantalla de auditoría del administrador con `actorName` (spec `frontend/008`);
  - los `StatusChange` y `PriorityChange` de `lifecycle`.
- **§4 Drivers:**
  - RF18 (auditoría) y RF12 (cambios de estado auditados);
  - RF02: el rol nuevo `AUDITOR`. El enunciado ya hablaba de "analistas";
  - RQ: la acción no puede fallar porque el servicio de auditoría esté caído, y no se puede perder ningún registro (entrega "al menos una vez" e idempotencia).
- **§6 Alternativas:**
  - cómo llegan los datos: el monolito los empuja (eventos o HTTP), o el servicio los lee;
  - qué se guarda: eventos tal cual o un modelo ya preparado para el análisis.
- **§7.2 Contratos:**
  - los eventos que consume (con el UUID de la incidencia);
  - la API de consulta, paginada;
  - qué ve el `AUDITOR` frente al `ADMIN`.
- **§7.3 Datos:**
  - qué pasa con `audit_logs` actual: migrarlo o dejarlo histórico;
  - retención;
  - privacidad: datos personales del actor.
- **§7.5 Seguridad:** el rol `AUDITOR` en el JWT; los registros de auditoría no se pueden modificar.
- **§8 ADR previstos:** el servicio de auditoría con su base de datos; el rol `AUDITOR`. Sustituye a la parte de auditoría de la spec `identity/008`.

---

## DD-004 · Incidencias normalizadas

**Responsable:** Fernando. **Revisores:** Javi (duplicados) y José (ciclo de vida).

**Objetivo.** Que los reportes de varios ciudadanos sobre el mismo problema se unifiquen en una incidencia normalizada, sin perder la relación entre cada reporte y su incidencia.

**Qué tiene que dejar decidido**

- **§2 Contexto verificable:**
  - hoy cada reporte es una incidencia;
  - hay candidatos a duplicado (misma categoría, menos de 100 m y 30 días; specs `search/005` y `006`) que el operador confirma o descarta desde la bandeja (PR #179);
  - rechazar por duplicado es un rechazo con texto libre (deuda D-L18).
- **§4 Drivers:** RF16 (duplicados); RF03 y RF06 (el ciudadano sigue viendo "su" reporte); RQ: trazabilidad de cada reporte con su incidencia normalizada mediante el UUID.
- **§6 Alternativas:**
  - modelo:
    - (A) entidad nueva "reporte" y la incidencia como agregado;
    - (B) incidencias enlazadas con una "principal";
  - quién decide la unión: el operador (como hoy) o una unión automática por encima de un umbral;
  - qué pasa con los estados y los avisos de los reportes unidos.
- **§7.2 Contratos:** cómo cambian la API de alta, "Mis incidencias" y el detalle (compatibilidad con el frontend actual).
- **§7.3 Datos:** la migración de las incidencias existentes y de los candidatos confirmados; el UUID (de acuerdo con el DD-001).
- **§10 Verificación:** dos ciudadanos reportan lo mismo, el operador los une, y cada uno sigue su reporte y recibe los avisos.
- **§8 ADR previstos:** el modelo de reporte e incidencia normalizada.

---

## DD-005 · Imágenes en un servicio externo

**Responsable:** Fernando. **Revisores:** Nacho (secretos y CI) y Juanjo.

**Objetivo.** Guardar las fotos y vídeos de las incidencias en un servicio externo (por ejemplo, Cloudinary) en lugar del disco del servidor.

Puede ser un documento corto: la interfaz `AttachmentStorage` del ADR-0010 ya está pensada para este cambio.

**Qué tiene que dejar decidido**

- **§2 Contexto verificable:**
  - adjuntos en disco detrás de `AttachmentStorage` (ADR-0010);
  - validación del tipo real del fichero y huella SHA-256;
  - las deudas D-12 (una sola instancia), D-14 (huérfanos), D-15 (sin cuotas), D-16 (MOV) y D-17 (EXIF y antivirus).
- **§6 Alternativas:**
  - Cloudinary, otro servicio (S3 o similar), o seguir en disco con un volumen;
  - subida directa desde el navegador (URL firmada) o a través del backend.
- **§7.4 Resiliencia:** si el servicio no responde, ¿falla la subida, se reintenta o se guarda en local y se sube después? ¿Qué ve el ciudadano?
- **§7.5 Seguridad y privacidad:**
  - la clave del servicio, solo en variables de entorno;
  - URL públicas o firmadas (hoy solo ve la foto quien puede ver la incidencia);
  - quitar el EXIF (posición GPS).
- **§7.6 Operación:** la cuota gratuita y los costes; qué hacen los tests y el CI, que no deben depender del servicio real.
- **§8 ADR previstos:** sustituye al ADR-0010.

---

## DD-006 · Panel de operación

**Responsable:** Javi. **Revisores:** Juanjo (endpoint del mapa) y Fernando (datos de la incidencia).

**Objetivo.** Un panel para operadores y técnicos con el mapa de incidencias, indicadores generales y filtros.

**Qué tiene que dejar decidido**

- **§2 Contexto verificable:**
  - la bandeja con filtros (spec `search/007`);
  - el endpoint del mapa en curso (issue #180);
  - `/map` "En preparación" en la navegación;
  - Leaflet (ADR-0012);
  - no hay estadísticas (RF15) ni análisis por zona (RF17).
- **§4 Drivers:**
  - RF08 (mapa), RF15 (estadísticas), RF17 (análisis zonal) y RF07 (filtros);
  - RQ: paginación o límite de puntos en el mapa;
  - RQ: SLO de latencia del panel (de acuerdo con el DD-007).
- **§6 Alternativas:**
  - indicadores:
    - consulta directa;
    - vista materializada;
    - tabla resumen alimentada por eventos;
  - el mapa:
    - todos los puntos de la zona visible con un límite;
    - agrupación en el servidor;
  - una librería de gráficas o gráficas propias. Una librería es una dependencia nueva y puede pedir ADR.
- **§7.2 Contratos:** los endpoints de indicadores y del mapa, con filtros comunes con la bandeja.
- **§7.3 Datos:** qué índices hacen falta. El experimento 4 lo mide.
- **§10 Verificación:** latencia del panel con 10.000 y 100.000 incidencias (experimentos 3 y 4).
- **§8 ADR previstos:** la forma de calcular los indicadores; la librería de gráficas si se añade.

---

## DD-007 · Observabilidad, SLI y SLO

**Responsable:** Nacho. **Revisores:** José y Juanjo.

**Objetivo.** Poder medir los atributos de calidad de toda la aplicación (monolito y servicios) con k6, Micrometer, logs estructurados, Prometheus y Grafana, y fijar los SLO que se comprueban en los experimentos.

**Qué tiene que dejar decidido**

- **§2 Contexto verificable:**
  - no hay Actuator, métricas ni objetivos de rendimiento escritos;
  - hay `X-Request-ID` en cada respuesta y en cada línea de log;
  - `show-sql: true` en `application.yml`;
  - no usamos Spring Security, así que `/actuator` no se puede dejar expuesto tal cual.
- **§4 Drivers:** RQ: entorno de observabilidad con k6, Micrometer, logs estructurados, Prometheus y Grafana (requisito del profesor); los cuatro experimentos de la práctica de k6.
- **SLI y SLO (sección 14 del temario, con la plantilla del documento de SLI/SLO):**
  - qué SLI se miden: latencia p50, p95 y p99 por operación; tasa de errores; disponibilidad de cada servicio; latencia de PostgreSQL; conexiones del pool;
  - qué SLO se proponen. Son **propuestas** hasta que la línea base del experimento 1 las confirme o las corrija;
  - qué alertas hay (umbral de advertencia y crítico).
- **§6 Alternativas:**
  - cómo se exponen las métricas sin abrir `/actuator` a cualquiera: puerto de gestión aparte, red interna de Docker o perfil;
  - logs estructurados en JSON (Logback) con el identificador de la petición propagado entre servicios;
  - Prometheus con extracción (*scraping*) o con *remote write* desde k6.
- **§7.6 Operación:**
  - los servicios nuevos en Docker Compose (Prometheus y Grafana) sin estorbar al arranque normal, por ejemplo con un perfil;
  - los paneles versionados en el repositorio.
- **§10 Verificación:** el kit común de k6 (scripts, inicio de sesión, umbrales y repetición tres veces) y el experimento 1 como línea base.
- **§8 ADR previstos:** el ADR de observabilidad y pruebas de carga.

---

## Calendario

| Hito | Qué pasa | Fecha |
|---|---|---|
| H0 · Arranque | Reunión: confirmar el reparto; crear `docs/design-docs/` con la plantilla; cada uno abre el issue de su DD | Miércoles 18 o jueves 19 |
| H1 · Borradores | El DD-001 completo, porque los demás dependen de él | Jueves 20 |
| | Los DD-002 a DD-007 con todas sus secciones, cada uno en su PR | Sábado 22 |
| H2 · Revisión cruzada | Cada PR revisada por sus revisores. Los desacuerdos van a la sección 11 | Domingo 23 y lunes 24 |
| H3 · Validación | Entrega de la versión preliminar de los siete DD en el Campus Virtual (una persona por grupo, en un .zip). El profesor la revisa antes de la sesión de laboratorio. Lo que cambie se registra en la sección 12 de cada DD | Entrega: **lunes 30 de noviembre, 23:59**. Sesión: **martes 1 de diciembre** |
| H4 · ADR | Los ADR derivados, y la actualización de AGENTS.md, `architecture.md` y el modelo C4 | La semana siguiente |

Después de H4 empieza la implementación, con spec y plan por funcionalidad como hasta ahora.

## Preguntas para el profesor (respondidas en la sesión del martes 1 de diciembre)

1. **¿Le parece bien un DD por cambio (los siete que proponemos)?** Le bastaba con un DD general, pero se quedan los siete.
2. **¿La comunicación entre servicios por HTTP es lo que espera?** Sí: HTTP con *outbox* le vale. Además, pidió **un contenedor para cada base de datos** (DD-001 y DD-002).
3. **El experimento 4, ¿lectura y escritura o volumen de datos?** Sobre todo volumen, pero los dos le valen: la práctica es una guía de experimentos.
4. **¿Fecha de la entrega final y entregas intermedias?** Principios de enero, sin entregas intermedias.

El resto de preguntas abiertas de cada DD las decide el equipo.
