# Validación funcional automática P5

Spec/plan015 aprobados por Juanjo. Refs #243/#441. Node22+, Git Bash,
PowerShell5.1 y Docker Desktop ya instalados; no instala ni modifica tecnología.
No es k6 ni otro experimento. No usa worktrees, volúmenes o datos de Exp2.

## Ejecutar

Desde la raíz del worktree de herramientas revisadas, una orden:

```bash
node scripts/validation/p5/cli.mjs
```

La primera vez crea ../urbanpulse-p5-final-auto en SHA960f96cc (head441
verificado al diseñar esta entrega). Nunca sobrescribe un destino no reconocido.
Usa proyecto/nombres/volúmenes urbanpulse-p5-final, puertos18173/18080/18082/
18025/19090/13000 en loopback y claves distintas. Si ya hay otro stack441 con
ese proyecto, se detiene: no lo renombra ni lo elimina. Mantener Exp2 intacto.

Pide la clave AEMET antes del build largo con PowerShell Read-Host -AsSecureString;
después construye en serie y arranca. La entrada es oculta. La guarda solo en
data/p5-final/.env ignorado dentro del worktree de aplicación; nunca en argumentos,
logs, manifiestos, Git o paquetes. Enter sin clave deja AEMET pendiente. No
enviar ese fichero ni ejecutar con trazas de shell. JWT se conserva en memoria.

Opciones, siempre manteniendo las mismas rutas al reanudar:

```bash
node scripts/validation/p5/cli.mjs --without-providers
node scripts/validation/p5/cli.mjs --without-aemet
```

La primera solo comprueba infraestructura; no acredita fuentes/contexto. La
segunda permite fuentes municipales sin pedir clave AEMET. No activar las fuentes
en una condición y después interpretar un caso cacheado como un refresco nuevo.
`--without-providers` no apaga un proveedor ya activado en una ejecución anterior;
en ese caso significa no iniciar nuevos casos de extracción. El modo sin red
de proveedores solo se acredita con configuración inicial apagada.

Salidas privadas por defecto: E:/UrbanPulse-p5-validacion-auto. Se guarda un
checkpoint ignorado por ejecución. Repetir la misma orden reanuda: no repite
POST sin reconciliar, no borra errores previos, ni sobreescribe informes/archivos.
Un POST ambiguo sin un único reporte identificable exige revisión; no se crea
otra incidencia a ciegas. Se crean como máximo tres incidencias funcionales.

Si aparece LOCK_EXISTS_REVIEW_REQUIRED, comprobar que no queda la primera
instancia trabajando. No quitar el bloqueo sin confirmar que quedó huérfano.
Conservarlo renombrado para diagnóstico después de esa comprobación; nunca
borrar state ni forzar una segunda instancia. Windows puede reutilizar PID.

Los servicios con parada registrada se recuperan primero al reanudar y en el
finally del proceso. Un cierre forzado del sistema puede impedir ese finally;
la siguiente ejecución verifica propiedad antes de arrancarlos. No detener
servicios ajenos para hacer sitio ni utilizar down -v/prune/restauraciones SQL.

## Resultado y límites

Consola: código de parada y estado por caso, sin respuesta sensible del proveedor.
report.json/report.md indican superado/fallido/pendiente, historial, SHA y hashes
de herramientas, UTC y alcance. Cada recogida produce un archivo nuevo con
manifiesto verificado y hash del tar.gz; nunca publica automáticamente.

La compresión usa nombres relativos desde el directorio de archivo: tar no recibe
E:/... ni E:\\... como argumento. Evita la interpretación de unidad como host
remoto de GNU tar en Git Bash, sin requerir cygpath ni opciones exclusivas de GNU.
Las rutas absolutas se conservan para Node/cwd y el cálculo de hashes.

Build/red/auth fallidos bloquean los casos dependientes. Espera de proveedores
limitada inicialmente a180s por caso: si no llega una primera copia, queda
pendiente y puede reanudarse después del intervalo normal; no se fuerza cron,
reintentos ni cuota. Mantiene municipal15mintrasfallo, AEMETPT1H/6llamadas/P7D,
elegibilidad6h/25km. 404/noobservación no se reemplaza por fixture.

Un recibo/foto únicos no prueban el algoritmo de incidencias duplicadas de otro
bloque. Una entrega que terminó antes del reinicio deja la ventana de recuperación
pendiente; no provoca más altas para obtener el resultado esperado. El replay
genérico conserva D-UC7. Historia al unir/separar, UI móvil, atribución legible,
panel0/1/N y AWS quedan explícitamente para revisión humana/coordinada.

La ejecución no apaga el stack al terminar para permitir esas revisiones. Su
salud no certifica proveedores reales ni todo F4. Los tests siguientes usan
dobles de proceso/API, claramente separados de evidencias del despliegue:

```bash
node --test 'scripts/validation/p5/*.test.mjs'
```

La prueba local del orquestador sin proveedores llegó al build Docker estándar,
falló y archivó el informe por la descarga de Maven; no se declara un arranque
completo, validación Windows o fuente real como realizada aquí.

## Evidencia Windows y reanudación tras01/01

La ejecución real de Juanjo con herramientas c0f06d98 está analizada en
docs/specs/urbancontext/015-validacion-integrada-automatica/evidencia-windows-20270101.md.
Conservar su paquete: las correcciones no transforman el fallo original en éxito.
Readiness espera hasta45s para observar el DOWN503 que puede tardar30s de JDBC;
liveness conserva10s. No se cambia el timeout ni el pool del producto.
Los probes guardan código HTTP y estado/error saneados en report.json.

La paginación de distritos y su sincronización local son casos distintos. Si la
primera copia llegó después del primer ciclo del backend, no se fuerza el ciclo
horario: queda WAITING_SCHEDULED_SYNC hasta observar la versión local correcta.
El diagnóstico posterior al refresco recoge solo agregados/fechas/cuota/métricas,
presencia de clave como booleano y una parada pública real. Nunca copia la clave,
URLs firmadas, logs completos ni filas privadas de incidencias.

Reanudar con la misma orden/rutas conserva historial y las tres altas existentes.
No vuelve a ejecutar los casos de alta/recuperación ya superados. Si el primer
contexto no tenía candidato o weather, no se rellena retrospectivamente: ese caso
visual puede necesitar una incidencia funcional posterior con un candidato real.

## Solo lo que sigue pendiente

El recorrido humano, con unión disponible por Swagger en960f96cc, separación,
dos tipos de fotografías, móvil y panel, está en
[validacion-visual-windows.md](../../../docs/specs/urbancontext/015-validacion-integrada-automatica/validacion-visual-windows.md).
No requiere actualizar herramientas ni repetir los casos automáticos acreditados.

Tras acreditar BD y distritos en Windows, no repetir la batería completa.
Los modos siguientes exigen estado/worktree previos reconocidos, mismas rutas y
ningún servicio pendiente de recuperación; conservan informes/paquetes anteriores.

```bash
node scripts/validation/p5/cli.mjs --diagnostics-only
```

Solo lectura sobre servicios/BD: agregados y HEAD público sin autenticación desde
external-data. No build/up, activación de proveedores, POST, caída, cambio de cuota
ni relleno de fotos. Sí escribe su nuevo informe/archivo privado y metadatos de
recogida. No borra un fallo fatal anterior del checkpoint ni lo da por superado.
El HEAD no llama a la operación AEMET ni acredita TLS de Java o contrato con clave.

Después de asociar visualmente una parada real en una incidencia funcional nueva:

```bash
node scripts/validation/p5/cli.mjs --check-selection 4
```

El4 es solo ejemplo: usar el id real de la URL. Solo para ese caso pendiente,
parada/recuperación del servicio propio y hashes/foto única; no crea una incidencia
ni selecciona un activo automáticamente. Un cambio de foto base exige revisión.
Guía visual, punto real Puerto y estado restante en
docs/specs/urbancontext/015-validacion-integrada-automatica/evidencia-windows-reanudacion-20270101.md.
