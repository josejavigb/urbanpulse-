# Cierre de P5 · entrega final y contribución a #389

Refs #243, #238 y #335. Este documento concreta el paso6 del plan014 aprobado;
no introduce otra funcionalidad, experimento, contrato ni SLO. El reparto vigente
está en [docs/reparto.md](../../../reparto.md) y los RF en [docs/rf.md](../../../rf.md).

## Qué corresponde a Juanjo

| Requisito del profesor/reparto | Estado técnico y evidencia | Qué falta para acreditarlo en la entrega |
|---|---|---|
| F4: microservicio, PostgreSQL propio, ingesta municipal/AEMET y refresco | 012/013/#402 y014/#434 integrados; resolución durable, recibos y copia de distritos. ADR-0017/0034 aceptados | Validar fuentes reales y configuración del despliegue; integración434 acreditada en b0225713 |
| RF21/RF22: territorio y activo próximo | Selección geográfica, candidatos acotados, selección local y fotos históricas; tests014 y cobertura geo equivalente por proceso | Casos V1/V3/V7/V8 del runbook, incluida procedencia y conservación de selección |
| RF23/RF24: contexto externo y vista | Weather opcional con fecha/unidades/atribución en el panel P5, OpenAPI versionado; AEMET real y charset acreditados por Juanjo | Validar una observación elegible o ausencia correcta sobre el despliegue; no ampliar permisos del contexto |
| RF26/R3/Q7: degradación y recuperación | Alta desacoplada, outbox común, última copia válida y recibos idempotentes; pruebas PostgreSQL/HTTP simuladas | V4–V6 y V9 reales, con cantidades/tiempos y sin borrar pendientes |
| R1/R2: paginación y trazabilidad | Distritos internos paginados; UUID en el sobre, evento estable y auditoría con UUID operativo; excepción RF08 en ADR-0016 | Verificar navegación de páginas en despliegue y el recorrido de historia; no inventar UUID por reporte |
| R4: observabilidad | Micrometer, salud, logs JSON, scrape interno y métricas de refresco/resolución/entrega | Destino Prometheus UP y series reales de todos los procesos; proveedores realmente activos para #389 |
| V1-01/V1-06: endpointRF08 y detalle | Endpoint y detalle integrados; permisos/recorrido acreditados y #205/#231 cerradas | Regresión conjunta de equipo tras integrar las nuevas pantallas; no reabrir permisos ya resueltos sin un defecto nuevo |
| Q4/Q8: Exp2 e informe propio | #370 integrada en0c859f8e; matriz33 y automatización#435 aprobada por Nacho sobre910895c6; preflight7ff6590e superado en Windows real | Corrección del exportador/preflight y ejecución por Juanjo en v0.2.1; análisis/tablas/capturas a partir de resultados originales. No se declaran oficiales ejecutadas |
| Documentación de diseño y contratos | DD-002, ADR aceptados, OpenAPI monolito/servicio y C4 versionados con014 | Identificar SHA realmente desplegado y aportar evidencias del recorrido integrado; no reescribir ADR aceptados |
| RF04/#335: dirección municipal | Spec011 en borrador, identidad por reportId acordada en DD-002 | Juanjo valida Q-1 (fuente/campos/CRS/licencia/huella); Fernando redacta ADR-0030; aprobar spec/plan antes de código |

RF04 sigue en el alcance final del repositorio aunque se priorice después del
microservicio obligatorio. Una fuente no verificada no se sustituye por direcciones
inventadas. El relleno de contextos antiguos (D-UC5) y la revisión de fotos
degradadas (D-UC6) están aplazados por acuerdo; no se convierten en trabajo nuevo.
D-UC7 sigue limitando el replay genérico, sin impedir la recuperación transitoria
del consumidor tipado. RF25 no incorpora modelos ni correlación nueva.

## Responsabilidades que no se trasladan a P5

- Javier implementa el panel/mapa y consume `IncidentDistrictsChanged`, incluyendo
  conjuntos vacíos/múltiples y orden de eventos. P5 publica y conserva su fachada;
  el caso V8 requiere comprobar juntos ambos extremos.
- Fernando mantiene permisos/reportes/adjuntos y el contrato RF04 de P2. P5
  conserva las fotos originales sin escribir sus entidades ni modificar su API.
- José mantiene auditoría/lifecycle/dataset. La validación no altera su restauración.
- Nacho coordina el canal común, SLO, AWS y la campaña de arquitectura final #389.
  P5 entrega configuración/evidencias de su servicio, no otro runner de rendimiento.

## Puertas de integración

1. #402 y #434 ya están integradas; no son bloqueos. #434 se fusionó con revisión,
   CI verde y protecciones comprobadas. La entrega documental #370 también está
   integrada. Las validaciones reales no se dan por hechas por haber integrado código.
2. Verificar el entorno de entrega: Compose remoto, misma clave interna en ambos
   procesos, destino interno correcto y proveedores configurados. Clave AEMET solo
   en external-data; API/gestión/BD internas no se publican al navegador.
3. Antes del cambio de modo, resolver las publicaciones pendientes del listener
   local con el equipo. No eliminarlas ni completar filas a mano.
4. Ejecutar el [runbook](validacion-despliegue.md) y registrar casos no ejecutados,
   fallidos y correctos por separado. Los tests no certifican AWS ni egress real.
   La [guía Windows](comandos-validacion-integrada-windows.md) prepara un proyecto
   independiente después de Exp2, con puertos/volúmenes separados.
5. C4, ADR, OpenAPI y variables deben corresponder al SHA desplegado. Conservar
   copia privada de las evidencias; no subir claves, datos personales o snapshots.

## Contribución metodológica a la medición de arquitectura final

El dueño de #389 es Nacho. Su alcance es repetir las operaciones de Exp1 y añadir
los indicadores nuevos del panel; **no** repetir Exp2/3/4 completos. Mantener una
máquina por experimento y al menos tres repeticiones por condición. Las siguientes
son verificaciones de preparación y lectura, no tasas/duraciones nuevas:

### Antes de medir

- Nacho identifica etiqueta final congelada y CI, kit/SLO efectivos y referencia
  de Exp1; P5 no etiqueta, cambia umbrales ni propone una tasa para hacerlos cumplir.
- Registrar identidad/dataset/configuración del monolito, auditoría y external-data,
  sus tres BD y recursos asignados. Si cambia dataset/esquema respecto a la línea
  base, José/Nacho documentan el procedimiento y el límite de comparabilidad.
- Registrar en external-data versiones/huellas y fechas de catálogos, observaciones,
  recibos iniciales, interrupciones de proveedor y pausas/cuota. Mantener la cadencia
  aprobada: no forzar importaciones antes de cada repetición ni apagar proveedores.
- La referencia del monolito no restaura automáticamente la base externa: el estado
  inicial de cada servicio debe constar. No truncar recibos ni inventar un reset
  para igualar repeticiones; cualquier procedimiento adicional lo acuerdan sus dueños.
- Comprobar destinos Prometheus, modo remoto, consumidores activos y reposo/outbox0
  como exige #389. Un cero con emisores desactivados no satisface esta puerta.

### Durante cada repetición

| Fuente | Datos que se conservan | Interpretación |
|---|---|---|
| k6 común | Fases UTC, operación, peticiones, p50/p95/p99, throughput, errores HTTP/checks y descartes cuando procedan | Datos del cliente; no sustituirlos por percentiles del servidor |
| Monolito/Prometheus | HTTP, CPU/memoria/GC, Hikari y pendientes/edad de publicaciones, entregas P5 | Correlación temporal; una cola o CPU alta no identifican por sí solas la causa raíz |
| external-data/Prometheus | HTTP/JVM/Hikari, resolución/reentrega, temporizadores de refresco por fuente/resultado y últimas comprobaciones/éxitos | Separar resolución con copias locales de extracción HTTP y de SKIPPED; NaN/ausencia no son cero |
| PostgreSQL y estado persistido | Conexiones/esperas disponibles, versiones/fechas/recibos y contexto confirmado | Acreditar qué BD observa cada exporter. Cero conexiones activas muestreadas no prueba ausencia de SQL |

Usar relojes UTC y ventanas de medida; conservar calentamiento y recuperación
como fases distintas. No añadir consultas SQL intensivas por petición ni etiquetas
por UUID/coordenadas. Si una operación no genera entregas externas, registrar esa
circunstancia, sin fabricar tráfico adicional que cambie el escenario de Nacho.
Anotar cualquier refresco coincidente con la medida, su fuente/resultado y duración.

### Después de cada repetición y en el informe

- Esperar y acreditar reposo/drenaje común; comparar agregados y conservar el
  estado de fuentes. Pendientes o failed_events no se borran para pasar la puerta.
- Generar las tablas con el kit acordado por Nacho, no a mano. Comparar la mediana
  de los tres p95/p99 y su mínimo/máximo; no sumar percentiles ni afirmar un p95
  global a partir de medianas. Mantener errores y resultados desfavorables.
- Relacionar SLI del cliente con observabilidad sin atribuir causalidad no demostrada;
  métricas ausentes quedan «no verificable». Las hipótesis se separan de los hechos.
- La comparación usa la máquina de Exp1/#389, no los valores absolutos del PC de
  Juanjo en Exp2 ni los de Fernando en Exp4. Los indicadores nuevos no tienen
  equivalente previo y se presentan sin una mejora porcentual inventada.
- Las pruebas de fallo/recuperación Q7 se documentan aparte: no mezclar sus latencias
  con las repeticiones normales. Capturas Grafana con operación, repetición y ventana
  UTC de la fase de medida, siguiendo el informe común.

No hay resultados de #389 en este documento. Las pruebas sin proveedores, la
evidencia AEMET del30/12 y el preflight de Exp2 acreditan cosas distintas; ninguna
sustituye el recorrido integrado final ni la medición sobre la etiqueta final.
