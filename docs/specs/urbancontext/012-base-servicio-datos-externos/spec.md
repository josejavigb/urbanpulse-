---
estado: implementada
modulo: urbancontext
rf: [RF23, RF26]
autor: Juanjo
fecha: 2026-12-26
---

# 012 · Base independiente del servicio de datos externos

Issue #243 · DD-002 · ADR-0022 y ADR-0027 aceptados. Primer incremento de la
extracción obligatoria; **no completa F4 ni autoriza contratos de contexto**.

## Objetivo

Disponer del proceso `external-data-service` y su PostgreSQL independiente,
medibles y desplegables, sin esperar decisiones que solo afectan al cálculo,
recepción de eventos o migración. No se retira ni cambia el contexto actual.

## Alcance

- Incluye: proyecto independiente `services/external-data/`, Java 17 y la misma
  versión Spring Boot 4 que `services/audit`; JDBC/Flyway propios, Dockerfile,
  Compose, health/readiness, Micrometer/Prometheus y logs JSON.
- Reutiliza el patrón integrado en `services/audit`, no su base ni sus tablas.
  Dependencias/versiones ya empleadas en el monolito/servicio y ADR-0027;
  sin Spring Security, broker, caché ni librería geográfica nueva.
- Fuera: endpoints de negocio, consultas a incidentes, petición/recibo de
  contexto, parser o producto AEMET todavía no verificado, importadores duplicados,
  extracción de `shared.geo`, proyección de distritos, relleno, RF04 y AWS.
- Esta base no tiene API de usuario ni receptor interno. No necesita copiar
  autenticación JWT ni exponer una ruta desprotegida para adelantar un contrato.
  La futura recepción usará ADR-0023, y cualquier futura API de usuario RS256.

## Criterios de aceptación

1. Dadas solo las credenciales de su PostgreSQL, cuando arranca el servicio,
   entonces abre su propio datasource y Flyway; no tiene dependencias Maven,
   credenciales ni consultas a las bases del monolito/auditoría.
2. Dada la base disponible, cuando se consulta su puerto interno de gestión,
   entonces `/actuator/health` informa UP. Si cae su base, health/readiness
   reflejan el fallo; liveness no depende de AEMET ni de la red de proveedores.
3. Dados monolito/auditoría detenidos y su PostgreSQL disponible, cuando se
   arranca solo external-data, entonces permanece operativo. El Compose usa
   `external-data-db`, volumen y credenciales propios, con `service_healthy`.
4. Dada una petición al puerto de gestión, cuando se consulta prometheus,
   entonces se exponen métricas HTTP/JVM/datasource sin claves, UUID, coordenadas
   ni etiquetas de usuario; logs ECS y requestId con el patrón común.
5. Dada la configuración Compose, cuando se habilita app/observability,
   entonces no se publica el puerto de gestión ni se incluye frontend en
   ninguna ruta nueva; el objetivo de scrape solo existe si el servicio arranca.
6. Dado un cambio de API involuntario, cuando se ejecuta OpenApiContractTest,
   entonces falla salvo actualizar explícitamente la instantánea propia.
   La instantánea inicial contiene cero endpoints de negocio; no inventa DTO.
7. Dado un cambio fuera de services/external-data o su configuración compartida,
   cuando corre CI, entonces el job propio no ejecuta su suite innecesariamente;
   si cambia el servicio, ejecuta `./mvnw -B verify` con PostgreSQL 16 real.

## Contrato y seguridad (ADR-0008, ADR-0022, ADR-0027)

Sin rutas públicas ni `/internal/v1/context-resolutions` en este incremento.
Puerto de aplicación 8080 dentro del contenedor, sin `ports` al host. Gestión
8081, interna, exposición solo `health,prometheus`. OpenAPI propio accesible
solo por red interna, con su prueba; no cambia docs/api/openapi.json del monolito.
No se copia el emisor de #387 ni se configura un destino de contexto ficticio.

Variables propuestas siguiendo el patrón audit:
`EXTERNAL_DATA_DB_URL`, `EXTERNAL_DATA_DB_USER`, `EXTERNAL_DATA_DB_PASSWORD` y
`MANAGEMENT_PORT` (8081 por defecto interno). La clave AEMET no se necesita para
este incremento y no se añade una clave de servicio sin receptor que la use.
No se guardan secretos en tests/README/Compose renderizado/logs.

## Eventos y datos

No publica ni consume eventos de negocio todavía. No crea una tabla de recibos,
observaciones o catálogos cuyo contrato no esté aprobado. Flyway queda habilitado
con ubicación propia; las migraciones de datos vendrán con su incremento, nunca
copiando flyway_schema_history del monolito ni editando migraciones integradas.
No modifica los catálogos, fotos, selección ni coordenadas actuales de P5.

## Impacto en otros módulos

- Propio: services/external-data y docs/specs/urbancontext/012.
- Compartido, declarado para revisar con Fernando/Nacho: docker-compose.yml,
  .env.example, CI por rutas, objetivo Prometheus y C4.
- José revisa coexistencia con audit-db/audit-service. No cambia su código.
- Sin cambios en incidents/lifecycle/search/identity/frontend ni frozen v0.2.0.
- C4 puede mostrar el proceso existente una vez implementado, pero conserva
  como Futuro el flujo de contexto/AEMET hasta que funcione; health no completa F4.

## Supuestos y aprobación

- [CONFIRMADO] ADR-0022 autoriza proyecto y base separados; ADR-0027 determina
  el patrón de observabilidad. #376 ya aporta un servicio independiente real.
- [CONFIRMADO] La fuente municipal anterior se verificó en #170. Esto no valida
  callejero ni AEMET, ni autoriza duplicar geometría/parser en otro proyecto.
- [CONFIRMADO] ADR-0029 aceptado mediante #392 y modelo inicial de reportes
  integrado en #353. La unión/separación y su cableado aún no están implementados.
- [INFERIDO] JDBC, sin JPA en esta base, como en audit; facilita propiedad de
  datasource y no impone aún un modelo de datos externo.
- [INFERIDO] Un solo proceso por servicio, sin puertos al host ni autenticación
  de usuario innecesaria al no existir API de negocio.

Sin preguntas de contrato pendientes **dentro de este incremento**. Fernando y
José aprobaron expresamente la spec y el plan en #391 el 26/12/2026. Se inicia
la implementación sobre develop 0a393cb9, con #387 ya integrada. Las decisiones
del incremento siguiente se separan en acuerdos.md y no bloquean esta base.

Implementación de esta base verificada con 9 tests del servicio, 3 de Compose,
arranque aislado y scrape real de Prometheus. La integración depende de CI y
revisión del código en #391; la aprobación anterior solo cubría spec/plan.
013/014 siguen como borradores y #243 permanece abierta.
