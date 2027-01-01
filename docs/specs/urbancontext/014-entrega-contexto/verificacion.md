# Verificación de 014

Implementación limitada a P5 y a los archivos de integración declarados en el
plan aprobado. Ningún cambio en identity/incidents/lifecycle/search/shared.delivery
ni en el código de la referencia congelada de Exp2. Sin dependencias nuevas.

| Criterio | Evidencia automatizada | Comprobación desplegada |
|---|---|---|
| CA1 alta sin HTTP en transacción y foto confirmada antes de completar publicación | ContextDeliveryIntegrationTest; ContextDeliveryListenerTest | Runbook pasos4–7, caída y recuperación reales |
| CA2 recibo estable, conflicto, paralelismo y rollback | ResolutionReceiptIntegrationTest; ContextResolutionControllerTest | Reentrega tras perder conexión, mismo recibo/foto |
| CA3 fotos/origen/selección y UUID operativo tras split | ContextHistoryIntegrationTest; regresiones de selección/auditoría P5 | Unión/split de dos incidencias distintas |
| CA4 foto aceptada inmutable y orden de eventos | ContextHistoryIntegrationTest; ResolutionReceiptIntegrationTest | Comparar foto previa/posterior al refresco |
| CA5 catálogo paginado/versionado y copia completa | DistrictCatalogPaginationTest; DistrictCatalogSyncTest; DistrictCatalogSyncIntegrationTest (HTTP simulado y PostgreSQL real); UrbanContextIntegrationTest | Coordinar consumo del evento con Javier; no modifica su listener |
| CA6 clave/rutas equivalentes/validación/límites | ContextResolutionControllerTest; ServiceKeyFilter | Claves distintas mantienen pendiente la entrega; no publicar claves |
| CA7 salud/métricas/recuperación | ManagementEndpointTest; ProviderHealthTest; Compose y pruebas de recuperación de013 | Pendiente validar servicios reales y registrar evidencia de #389 |
| CA8 ausencia de foto histórica/backfill | ContextHistoryIntegrationTest; endpoints existentes y prueba UI de ausencia | Incidencia antigua sigue404, sin relleno automático |
| Weather opcional, unidades, procedencia y ausencia | ContextResolverTest; WeatherEligibilityTest; AemetClientTest; UrbanContextPanel.test.tsx | Observación elegible con clave privada del responsable |

Regeneración de contratos (no editar snapshots ni tipos a mano):

```bash
./mvnw -f services/external-data/pom.xml -Dtest=OpenApiContractTest -DupdateSnapshot=true test
./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test
cd frontend
npm run generate:api
npm run generate:urban-context
npm run lint
npm run build
npm test
```

Suite de cierre: `./mvnw -f services/external-data/pom.xml -B verify`,
`./mvnw -B verify`, `node --test services/external-data/compose.test.mjs`.
Los comandos del entorno pueden incorporar su configuración Maven/Java sin
modificar el repositorio. Anotar los resultados reales al terminar, no inferirlos.

El contexto entregado semánticamente inválido se registra como no disponible
sin lanzar. Un fallo transitorio o de commit sí permanece en el registro durable.
El replay genérico sigue limitado por D-UC7. D-UC5 y D-UC6 son aplazamientos
aceptados, no funcionalidades completadas. La selección de activos sigue local.
Las métricas de intentos de resolución no equivalen a recuentos SQL confirmados.

## Resultados locales del 30 de diciembre

- Servicio externo: `verify` completo, 180 tests sin fallos ni omisiones.
  Tras completar el contrato OpenAPI, sus nueve pruebas de contrato/web/selección
  y la regeneración del contrato volvieron a pasar. La regresión adicional de
  límite/orden de activos y antigüedad dejó cuatro tests del selector en verde.
- Entrega e historial: doce tests de integración/unidad en verde, incluidos el
  rollback, la recuperación, el DTO inválido y los eventos desordenados.
- Frontend: 77 archivos, 991 tests en verde; lint y build correctos.
- Compose: seis tests en verde. OpenAPI de ambos procesos regenerado y verificado.
- La suite general posterior está acreditada en la actualización siguiente;
  comprobar siempre el CI del head vigente antes de integrar.
- Las validaciones desplegadas de la tabla siguen pendientes: los tests locales
  no acreditan el despliegue, las fuentes activadas ni las mediciones de #389.

## Actualización del31de diciembre

- Head7f33e2bd: CI completa verde, incluyendo `verify` del backend y servicio
  externo, contratos, modularidad, frontend/P5UI, humo y CodeQL:
  [ejecución52980295891](https://github.com/josejavigb/urbanpulse-/actions/runs/52980295891).
- Verificación local posterior a #402/#432:16tests de entrega/historia/catálogo,
  modularidad y OpenAPI correctos; `verify` externo182tests y Compose6 correctos.
- Lint/build frontend correctos. La ejecución local general mostró un fallo en
  InboxPage(OPERATOR); el caso pasó aislado sin cambios en pruebas ni código,
  y la suite completa del frontend pasó en CI del mismo head. No se presenta
  esa ejecución local general como completada en verde.
- [Comprobación real Docker sin proveedores](validacion-sin-proveedores-20261231.md):
  readiness503/liveness200 ante caída de BD y recuperación sin reiniciar la
  aplicación; reinicio posterior correcto. No cierra el recorrido con datos reales.
- [Cierre de entrega y contribución metodológica a #389](cierre-entrega.md):
  requisitos propios, responsabilidades y puertas todavía pendientes. No añade
  un runner, tecnología, escenario o SLO ni contiene resultados oficiales.

## Regresión de aislamiento de la prueba de distritos

La CI del head59c6b499 detectó que DistrictCatalogPaginationTest podía reutilizar
un catálogo de otra clase con la misma huella sintética. La primera página solo
tenía una entrada y su cursor era null; la llamada posterior empezaba la versión
nueva en lugar de comprobar el cursor. No era una mutación de versiones en producción.

Reproducido localmente ejecutando CatalogPersistenceIntegrationTest antes de
DistrictCatalogPaginationTest:7tests,1fallo. La corrección limpia solo las tablas
de catálogo del PostgreSQL de pruebas, dentro del rollback de @Transactional,
y conserva todas las aserciones; además exige el id inicial y un cursor no vacío.
Mismo orden después:7tests sin fallos/errores/omitidos. Test marcado regression.

```bash
./mvnw -f services/external-data/pom.xml -B -Dsurefire.runOrder=alphabetical \
  -Dtest=CatalogPersistenceIntegrationTest,DistrictCatalogPaginationTest test
```

No cambian CatalogStore, el endpoint, las migraciones, el contrato ni el artefacto
comprobado en Docker. Verificar el CI del head corregido; el fallo59c6b499 no se
presenta como verde ni se resuelve relajando una aserción o relanzando sin cambios.
