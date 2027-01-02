# Plan propuesto · 015 · Validación integrada automática

Spec: [spec.md](spec.md), aprobada expresamente por Juanjo junto con este plan.
La implementación agrupa preparación/Compose/API en core.mjs/runtime.mjs y
orquestación/casos en workflow.mjs/cli.mjs; archivo en archive.mjs. Son los mismos
pasos y responsabilidades, sin dependencias ni contratos adicionales. El workflow
CI propio p5-validation.yml ejecuta solo tests de esta herramienta sin proveedores.

## 1. Preparación y aislamiento

- scripts/validation/p5/{cli,workspace,compose,state}.mjs y README.md.
  Validar SHA/limpieza/nombres/proyecto/volúmenes y rutas independientes de Exp2.
  Reutilizar overlay014, sin copiar lógica del kit k6 ni editar sus archivos.
- Tests Node con repositorios temporales/puerto ocupado/destino existente,
  simulación de subprocess solo para pruebas unitarias, nunca evidencia real.
- CA1/3/7: rechazo antes de mutar, worktree nuevo, check de drift y bloqueo propio.
- Verificar node --test 'scripts/validation/p5/*.test.mjs'; pruebas Compose014.
- [x] Código y tests de preparación/aislamiento en core/runtime; sin tocar Exp2.

## 2. Credenciales y bootstrap

- scripts/validation/p5/{credentials,bootstrap}.mjs y read-secret.ps1.
  Secretos en fichero ignorado, creación exclusiva, no sobrescribir credenciales
  de un stack poblado. PowerShell Read-Host -AsSecureString, escrituraUTF8 sinBOM
  del dato privado sin stdout; no pasar valor de clave por argumentos.
- Build serial/arranque reutilizando Dockerfile estándar, comprobar salud sin
  proveedores antes de activarlos. Operaciones registradas con campos permitidos.
- CA2/3: tests de redacción de claves/JWT/URL/cuerpos, errores de procesos,
  configuración heredada Exp2, prompt cancelado y fichero privado ya existente.
- Verificar tests Node y comando prepare sin proveedores en entorno autorizado.
- [x] Configuración exclusiva y entrada PowerShell implementadas; Windows real pendiente.

## 3. Fuentes reales y API

- scripts/validation/p5/{providers,api,cases}.mjs.
  Esperar refresco normal con timeout/checkpoint; salud, SQL agregado, versiones,
  weather/unidades/procedencia. Usar cuentas dev, categorías reales y contratos
  vigentes; límites explícitos de altas funcionales, sin ningún generador de carga.
- CA4/5: tests401/403/422, proveedor pendiente, weather opcional/antiguo, respuesta
  incompleta, timeout y alta incierta. Nunca repetir automáticamente un POST ambiguo.
- Verificar tests; ejecutar fuentes reales solo con acceso/clave. Si no existen,
  registrar el bloqueo sin fixture que sustituya a la descarga.
- [x] Casos/probes implementados y tests correctos. Fuentes reales pendientes por red/clave.

## 4. Fallos y recuperación

- scripts/validation/p5/{recovery,evidence}.mjs.
  Estado antes/después, stop/start solo servicios propios, readiness/liveness,
  outbox/recibo/foto por identidad de ejecución y selección, recuperación con
  intervalos existentes. Reconciliar cada acción antes de reanudar; no SQL mutante.
- CA6/7: tests de servicio/BD/backend caídos, llamada Docker fallida, proceso
  interrumpido, identidad cambiada, error de permisos y recibo/foto duplicados.
- Verificar tests y casos funcionales reales sin proveedores cuando no dependan
  de una copia; no declarar completo un caso cuya precondición falte.
- [x] Recuperación y reconciliación implementadas/testeadas; pruebas integradas reales pendientes.

## 5. Informe, archivo y entrega

- scripts/validation/p5/{report,archive}.mjs, tests y README.md; enlaces desde
  runbook014/cierre-entrega.md, fragmento changelog.d bajo #243.
- CA8: tests hash distinto, copias incompletas, secretos, symlinks, fallo de
  disco y reanudación; tabla superado/fallido/pendiente y checklist visual.
- Dos instrucciones finales previstas: obtener worktree herramientas revisadas;
  ejecutar cli con SHA destino. No prometer que basta una orden si el preflight
  real falla. Ninguna tarea programada ni publicación automática.
- Verificación final Node/Compose y suites prescritas por AGENTS/CI; OpenAPI,
  C4 y ADR sin cambios porque no se altera aplicación/contrato/arquitectura.
- [x] Informe, hash/copia/archivo y README implementados; verificacion.md distingue resultados reales y unitarios.

Tras los paquetes reales, la misma CLI admite recogida dirigida sin repetir casos
acreditados: --diagnostics-only (lectura + HEAD raíz público sin clave/API) y
--check-selection ID (selección manual previa, comparación de foto durante caída
del servicio propio). Sin nuevas altas automáticas, contratos, aplicación, cuotas
o tecnología. Tests de exclusión de modos, ids, ausencia/cambio de selección y
recuperación; las comprobaciones visuales y del proveedor siguen explícitas.

## Riesgos y límites

- Proveedor403/cuota/estación sin datos: pendiente explicada, no bypass/relajación.
- Build bloqueado por red: fallo de infraestructura, no prueba de producto.
- Memoria host: no arrancar cargas ni modificar asignación Docker de Exp2.
- Autenticación, cuentas y datos de desarrollo exclusivos del proyecto propio.
- Relleno y replay genérico conservan D-UC5/6/7; UI/historia requieren observación
  humana. El consumidor de distritos se verifica junto a Javier; AWS/#389 con Nacho.
