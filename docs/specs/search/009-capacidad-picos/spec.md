---
estado: borrador
modulo: search
rf: [RF03, RF08]
autor: Juanjo
fecha: 2026-11-15
---

# 009 · Preparación de capacidad y pico

## Actualización autorizada · hotfix Exp2 · 28/12/2026

Juanjo autoriza expresamente corregir el presupuesto VUs/cuentas del mapa en
una rama hotfix desde main, PR contra main y solo scripts/docs, tras la revisión
de Nacho en #370. Es una corrección del adaptador: mapa puede compartir diez
cuentas; altas conservan hasta cincuenta distintas. Los manifiestos deben
registrar ambos presupuestos. KIT_VERSION1.1.0 identifica el cambio; la campaña
oficial pasa a la futura v0.2.1, sin mover etiquetas ni cambiar aplicación,
datasetv2/huella, HS256, SLO o configuración efectiva del backend/PG.

Criterios de la corrección:100VUs de mapa autentican solo diez operadores y
reparten sus tokens; los tres modelos mantienen VUs declarados; altas>50 se
rechazan; src/frontend/configuración/generadorSQL son idénticos a v0.2.0 y
la evidencia runtime se verifica sin exponer secretos. Mapa abierto40/80/160/320
según Nacho; matriz y cualificación adicionales en
[campaña v0.2.1](campaign-v021/README.md), pendientes de revisión final.
No modifica Exp3/4 ni activa una campaña o un proveedor. El hito de preparación
histórico descrito debajo no sustituye este estado vigente.

Issue: [#182](https://github.com/josejavigb/urbanpulse-/issues/182).

> **Nota (2026-12-10):** con el reparto vigente (`docs/reparto.md`, Q2), el kit común de k6 es de Nacho (spec [`shared/002`](../../../../docs/specs/shared/002-kit-k6-y-linea-base/spec.md), #338): donde aquí dice Fernando para el kit, sus cuentas, sus métricas o sus SLO, léase Nacho. La capacidad sigue siendo de Juanjo y el pico, de Javi. Lo autorizó Juanjo en la revisión de #338.

## Objetivo

Preparar Exp2/Exp3 del Bloque 2 sin esperar al merge de RF08 ni duplicar el kit del Bloque 1. El hito es diseño, utilidades puras, ejemplos sintéticos y pruebas locales; no es una medición de capacidad.

Juanjo autoriza expresamente preparar spec, plan y módulos provisionales sin pausas intermedias. Esta spec permanece en borrador para la adaptación al kit y los acuerdos de medida; las dependencias pendientes no impiden preparar estas utilidades.

## Alcance

- Incluye: modelos de carga, comparación control/pico mixto, ventanas temporales, payloads únicos desde muestras externas, previsualización sin red y protocolo de análisis/restauración.
- Fuera: ejecutor HTTP, autenticación, observabilidad/exportadores, kit común, carga SQL/restauración, métricas de servidor nuevas, SLO definitivos, mediciones finales y optimizaciones.
- Ramas separadas desde develop; no se incorpora código de RF08. El contrato de lectura es el acordado en [PR #181](https://github.com/josejavigb/urbanpulse-/pull/181), sin cambios.
- Node y node:test ya existen en el repositorio. No se instala k6 ni se añade tecnología/dependencia. El kit y su ADR los entrega Fernando.

## Criterios de aceptación

1. Dado un perfil válido de capacidad, cuando se previsualiza, entonces genera exactamente un escenario y diferencia VUs crecientes, tasa fija y tasa creciente. Cada operación se mide en una ejecución separada.
2. Dados parámetros ausentes, negativos, fraccionarios donde k6 exige enteros, etapas incoherentes o maxVUs menor que preAllocatedVUs, cuando se valida, entonces falla sin producir una configuración ejecutable.
3. Dado el pico mixto, cuando se genera, entonces hay dos escenarios de llegada creciente concurrentes, altas y mapa, con cinco fases sincronizadas y presupuestos VU separados.
4. Dado el control de altas, cuando se genera, entonces conserva exactamente la carga de altas y la duración del mixto, mientras las lecturas de mapa permanecen en su tasa base.
5. Dados límites temporales de fase, cuando se identifica la ventana de una petición, entonces los intervalos son cerrados por la izquierda y abiertos por la derecha; el drenaje final no se confunde con recuperación observada.
6. Dadas muestras externas válidas e índices globales de iteración distintos, cuando se construyen altas, entonces hay títulos trazables únicos y no se reutiliza una muestra al agotarse el pool. Agotamiento invalida el ensayo: el adaptador deberá abortar, no omitir peticiones en silencio.
7. Dadas muestras duplicadas o coordenadas/categorías no válidas estructuralmente, cuando se validan, entonces se rechazan. Pasar esta comprobación no certifica municipio ni separación espacial: los valida José antes de medir.
8. Dado el comando de previsualización, cuando se ejecuta con un ejemplo, entonces solo imprime JSON provisional sin HTTP, credenciales o mediciones; opciones desconocidas/perfiles ausentes producen error.
9. Dado el protocolo de resultados, cuando se prepara una ejecución futura, entonces exige restauración, tag congelado, hardware constante, tres repeticiones por configuración y métricas por operación/fase, sin inventar SLO o cuellos de botella.
10. Dado el CI existente, cuando corre, entonces ejecuta las validaciones nuevas en un paso propio, sin workflow duplicado ni cambios en los pasos ajenos.

## Contrato (ADR-0008)

No se crea ni modifica API. Se medirán POST /api/v1/incidents (201) y GET /api/v1/search/map-incidents (200). El alta usa title, description, categoryId, latitude, longitude y locationSource=MAP. El mapa usa área <=0,5° por eje, filtros acordados, limit 1–1000 e items/truncated; sin paginar automáticamente.

El kit común resolverá base URL, autenticación, timeouts, checks y tags. Los nombres createIncident/readMap en la salida provisional son puntos de conexión, no una nueva interfaz impuesta a Fernando. No se usa setup/login dentro del tiempo de la operación.

## Diseño de escenarios

- Exp2: una operación (create o map) y un modelo por ejecución; ramping-vus, constant-arrival-rate o ramping-arrival-rate. Los modelos crecientes alternan rampas y mesetas estables. Calentamiento previo fuera de las ventanas comparadas.
- Exp3: dos ramping-arrival-rate con startTime=0 y ventanas base → subida → pico sostenido → bajada → recuperación a carga base. Misma carga de altas para mixto y control; en el control el mapa mantiene su tasa base.
- Cada duración, tasa, target VUs, preAllocatedVUs y maxVUs es entrada explícita. Los números de examples.json son sintéticos, no valores finales ni una declaración de capacidad.
- El protocolo completo de medida está en [protocolo.md](protocolo.md); el uso de módulos, en [README](../../../../scripts/performance/block2/README.md).

## Eventos (ADR-0004)

Las utilidades no publican ni consumen eventos. Las futuras altas disparan los consumidores existentes de contexto y duplicados. Avisos/correo se observan cuando las operaciones medidas realmente los produzcan, no se atribuyen automáticamente a toda alta.

## Datos (ADR-0005)

Sin migraciones ni generador SQL. José entrega snapshot, identificador/hash, restauración y muestras representativas de Málaga. No se fabrica una distribución municipal con una caja rectangular ni se reutiliza el centro de distrito como coordenada constante.

Las muestras se consumen sin reemplazo por índice global de iteración del escenario; sin contador local por VU. Se registrarán categorías, distancia a datos precargados y proporción real de duplicados usando validación existente compartida, no otra implementación JS de Haversine.

## Impacto en otros módulos

- Sin cambios en backend, frontend, dependencias, Compose o contrato OpenAPI.
- Fernando mantiene íntegra propiedad del kit, métricas, SLO, autenticación y recursos del generador. Los módulos se trasladan/adaptan a su estructura cuando exista.
- José mantiene datos, restauración y aceptación espacial; aquí solo se validan estructuras de muestras.
- Integración acotada: añadir al workflow CI existente un paso node:test para scripts/performance/block2, con el Node 22 ya configurado. No se cambian otros pasos ni se instala k6.

## Supuestos y preguntas abiertas

- [CONFIRMADO] Reparto: Fernando B1, Juanjo B2, José B3, Javier B4, Nacho B5.
- [CONFIRMADO] develop revisado en 50b3950; no hay kit, métricas o dataset publicados. RF08 en PR #181.
- [CONFIRMADO] Esta entrega no hace mediciones finales ni asume RF08 integrado.
- [PENDIENTE para ejecutar] Fernando: interfaz/path del kit, cuentas/tokens, SLO por operación, métricas y recursos efectivos.
- [PENDIENTE para ejecutar] José: snapshot/restauración, muestras municipales suficientes y distribución representativa.
- [PENDIENTE para medir finalmente] Tag congelado y hardware común; tasas/duraciones/presupuestos y tolerancias elegidos mediante ensayo y acuerdo.
- Estas entradas son parámetros/dependencias del futuro adaptador. No impiden verificar el hito de preparación, autorizado expresamente por Juanjo.
