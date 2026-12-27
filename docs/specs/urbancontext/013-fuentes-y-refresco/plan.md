# Plan propuesto · 013 · Fuentes y refresco

Spec: [spec.md](spec.md). Refs #243. **Pendiente de aprobación**, no iniciado.
Se presenta junto a la spec por petición del responsable; no habilita build
antes de aprobar spec/ADR-0017, empaquetado compartido y este plan (AGENTS.md).
Pasos pequeños; cada paso termina compilando y en verde.

## 1. Único núcleo geo/parser y compilación reproducible

- Ficheros propuestos: `libs/urban-data/pom.xml`, `libs/urban-data/src/main/java/`
  con las cuatro clases puras de `shared.geo` y núcleo del parser municipal;
  sus tests. Mantener nombres públicos geo; `package-info` Modulith sigue en
  monolito. `GeoJsonCatalogParser` actual queda adaptador Spring con firma y
  enum UrbanSource compatibles. La biblioteca no importa Spring/JPA ni el
  enum del monolito; recibe formato/tipo puro.
- Cambios declarados para Nacho/Fernando: dependencia local en `pom.xml` raíz
  y `services/external-data/pom.xml`; build previo en Dockerfile raíz y externo,
  contexto selectivo de Compose y jobs consumidores de `.github/workflows/ci.yml`,
  `performance-smoke` y build Java de CodeQL si lo precisa. No convertir raíz
  en agregador ni mover backend. Documentar primer install en `docs/development.md`.
- Tests CA1: `GeoPointTest`, `GeoDistanceTest`, `GeoTerritoryTest`,
  parser core y `GeoJsonCatalogParserTest` del adaptador.
  Fixtures existentes (incluido EMT), mismos resultados antes/después.
- Verificar: `./mvnw -f libs/urban-data/pom.xml -B install`, después
  `./mvnw -B -Dtest=GeoJsonCatalogParserTest,ModularityTests test` y compilación
  del servicio. Comprobar clon sin artefacto previo en CI/Docker; el install
  es prerrequisito explícito, no una dependencia disponible en Maven Central.
- [ ] Hecho. Detenerse si el empaquetado acordado resulta distinto.

## 2. Modelo y migraciones de la BD externa

- Ficheros: nuevas migraciones `services/external-data/src/main/resources/db/migration/`
  con timestamp libre; paquetes propios `catalog`, `weather`, `refresh`.
  Catálogo/versiones activas/estado, observaciones y presupuesto/pausas/exclusión.
  Sin migraciones del monolito ni edición de migraciones integradas.
- Tests CA4/5: `CatalogPersistenceIntegrationTest`,
  `WeatherPersistenceIntegrationTest`, `RefreshStateIntegrationTest` con
  PostgreSQL 16: rollback, unicidad, corrección, repetición y dos propietarios.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=CatalogPersistenceIntegrationTest,WeatherPersistenceIntegrationTest,RefreshStateIntegrationTest test`.
- [ ] Hecho.

## 3. Importación municipal con publicación atómica

- Ficheros: adaptadores propios `catalog`/`providers/municipal`; reutilizar
  TLS FNMT, URLs/fixtures verificadas y núcleo del paso 1. Lectura HTTP fuera
  de transacción; validación completa antes de activar versión.
- Tests CA1/4/5: `MunicipalImportIntegrationTest`, fuentes vacías/incompletas,
  fallo a mitad, misma huella, EMT deduplicada y exclusión tras reinicio.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=MunicipalImportIntegrationTest test`.
- [ ] Hecho.

## 4. Normalización meteorológica y elegibilidad

- Ficheros: `weather/AemetObservationParser`, DTO/value objects y selector
  puro con Clock; tests/fixtures copiadas de las muestras saneadas sin alterar
  los originales ni duplicar lógica geo. Copiar fixtures de datos es válido;
  copiar algoritmos geo/parser para mantener dos versiones no.
- Tests CA2/3: `AemetObservationParserTest`, `WeatherEligibilityTest`: unidades,
  opcionales/cero, offset, intervalos, futuro, frontera 6 h/25 km y justo fuera,
  estación próxima inválida frente a otra elegible, desempate y ausencia.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=AemetObservationParserTest,WeatherEligibilityTest test`.
- [ ] Hecho.

## 5. Cliente AEMET restringido

- Ficheros: `providers/aemet` y configuración propia. Patrón HTTP/TLS y
  Resilience4j aprobado; sin SDK/dependencia nueva ni modificar deliver común.
- Tests CA4/6: `AemetClientTest`: HTTP y estado del sobre, dos pasos, caducidad,
  autenticación frente a descarga, cuerpos/tipos inválidos, TLS/destino,
  redirects/userinfo, no clave en segunda petición/logs. Respuestas sintéticas
  de errores identificadas como tales; no fingir sobre real 6172X.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=AemetClientTest test`.
- [ ] Hecho.

## 6. Presupuesto, refresco, retención y concurrencia

- Ficheros: orquestadores `refresh`, repositorios/servicios propios,
  programación/configuración `application.yml`; Clock inyectado. Reserva de
  llamadas persistida antes de HTTP y exclusión con vencimiento recuperable;
  no conexión JDBC retenida durante la llamada. Integrar circuito/retry ya
  disponibles; cada intento consume el presupuesto global, no uno por capa.
- Tests CA4/5/6/7: `RefreshPolicyTest`, `AemetRefreshIntegrationTest`,
  `RetentionIntegrationTest`: 6 llamadas/h entre tareas y reinicios, 429 con
  fecha/segundos/ausente, pausa persistida, no bucle 401, máximo un retry,
  reloj avanzado, purga 7 d y copia municipal/meteorológica independiente.
  Recibos/fotos de 014 no existen aquí; no crear FK que obligue a borrarlos.
- Verificar: `./mvnw -f services/external-data/pom.xml -B -Dtest=RefreshPolicyTest,AemetRefreshIntegrationTest,RetentionIntegrationTest test`.
- [ ] Hecho.

## 7. Operación, contrato y verificación final

- Ficheros: health/métricas propios, tests de logs/configuración,
  `services/external-data/README.md`, `.env.example`, Compose solo variables
  consumidas por el servicio, C4 y ADR-0017. `docs/api/openapi.json` del
  monolito no debe variar; externo sin rutas de negocio en este incremento.
- Tests CA7/8: `ProviderHealthTest`, `ExternalDataConfigurationTest`,
  `ExternalDataLoggingTest`, regresiones existentes del servicio y del monolito.
- Verificar biblioteca install; `./mvnw -f services/external-data/pom.xml -B verify`;
  `./mvnw -B verify`; `docker compose --profile app config --quiet`;
  build Docker ambos consumidores; comprobación C4/OpenAPI y diff/status.
  No usar clave/proveedores en CI. Validación real controlada posterior con
  clave del responsable, destino/quota confirmados y hashes sin secretos.
- [ ] Hecho.

## Correspondencia y límites de revisión

| CA | Pruebas que lo acreditan |
|---|---|
| 1 | Paso 1 + MunicipalImportIntegrationTest |
| 2 | AemetObservationParserTest |
| 3 | WeatherEligibilityTest |
| 4 | Persistencia + MunicipalImportIntegrationTest + AemetRefreshIntegrationTest |
| 5 | RefreshStateIntegrationTest + AemetRefreshIntegrationTest |
| 6 | AemetClientTest + RefreshPolicyTest + AemetRefreshIntegrationTest |
| 7 | RetentionIntegrationTest + ProviderHealthTest |
| 8 | ExternalDataConfigurationTest + ExternalDataLoggingTest |

Los nombres nuevos son propuestos, no tests ya ejecutados. Al implementar,
registrar comandos/salida reales; no marcar CA por preparar esta tabla.

P5 toca geo/parser propios y servicio nuevo. Cambios de build compartidos
requieren revisión de Nacho/Fernando. No tocar identity/incidents/lifecycle/search,
frontend, audit, run.sh/kit congelado, esquemas ajenos, RF04 ni recepción 014.
Sin índices especulativos, PostGIS, caché o nuevo broker. Migraciones/constraints
mínimas del modelo propio sí forman parte de esta propuesta.

## ¿Qué haría fallar esto?

- Cuota real inferior al presupuesto local: bajar configuración/pausar antes
  de activar, sin afirmar autorización del proveedor por esta cifra.
- Destino de descarga real distinto: denegar y verificarlo, sin allow-all.
- Lote inválido o caída: conservar versión anterior sin fingir frescura.
- Memoria/HTTP/JDBC retenidos durante refresco: límites y prueba concurrente.
- Build limpio no resuelve biblioteca: comprobar paso previo en TODOS los
  consumidores antes de integrar, sin depender del repositorio Maven local.
