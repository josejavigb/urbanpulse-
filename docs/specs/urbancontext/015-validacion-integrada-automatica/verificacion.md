# Verificación015

Spec/plan aprobados expresamente por Juanjo antes de implementar. Cambios solo
de herramienta/documentación/CI propio; no aplicación, contratos, arquitectura,
tecnologías, referencia o evidencia de Exp2. No hay tareas programadas.

## Automatizadas, no evidencia de proveedores reales

33tests Node correctos: CA1→entorno heredado/propiedad ajena antes de stop/rutas Exp2;
CA2→configuración exclusiva, secretos independientes y rechazo de secretos;
CA3→timeout/probe/API/auth; CA4→weather obligatorio/opcional/antiguo/distancia;
CA5→POST incierto/reconciliación y selección conservada por comparación;
CA6→caída/recuperación simulada, foto alterada y finally;
CA7→checkpoint/historial/servicio pendiente e interrupción sin casos posteriores;
CA8→archivo/secretos/symlink/overwrite.
Regresión de secretos: se rechazan también claves JSON entre comillas, incluidos
AUDIT_SERVICE_KEY y JWT_PRIVATE_KEY, sin depender de un formato dotenv/PEM.
Revalidar arranque/salud conserva el estado anterior en historial, sin cambiarlo
previamente a pendiente para forzar el nuevo probe.
Regresión de compresión Windows: E:/... y E:\\... con espacios reproducen en rojo
los argumentos absolutos anteriores. Ahora tar recibe solo nombres relativos y
Node configura el cwd nativo. Compresión/extracción real en Linux comprueba el
manifiesto, hash de contenido no ASCII y conservación del original. No acredita
una ejecución real de Git Bash/Windows; esa comprobación queda para el PC.
Regresión de reanudación: una foto previa alterada no puede acreditarse como
conservada al reconciliar un caso interrumpido (rojo antes del arreglo, verde después).
Regresión job audit: prueba fallida antes de corregir el nombre del scrape y
verde después. No se modifica la configuración de observabilidad compartida.

Comando: node --test 'scripts/validation/p5/*.test.mjs'. Se usan procesos/API
doblados exclusivamente en tests; sus éxitos no se incorporan a reportes reales.

## Ejecución real parcial del orquestador

Linux, modo --without-providers sobre worktree nuevo en SHA960f96cc. Crea
configuración privada/estado y comprueba Compose/aislamiento reales. Llega al
build Docker estándar y termina build fallido/BUILD_FAILED; quince casos
dependientes pendientes en esa versión inicial. Sin arranque, credencial AEMET,
altas ni descargas reales. No se presenta como Windows validado.

Paquete privado0887b33f-f0c7-4e71-a47c-5a1c78e2a6e7-1798824274080.tar.gz,
SHA25660d374c0bb23ef08c211776b24035bad42c1a0a9a7932c673247dd1e61dfadec.
Corresponde al desarrollo local anterior al commit (no código integrado); la
versión final añade identidad/hash de herramientas y casos no ejecutados explícitos.
La copia sellada demuestra conservación del error y pendientes, no saludUP.

El build directo previo acredita fallo al descargar Maven3.9.11. Consulta oficial
municipal bloqueada por CONNECT403 de pasarela, HTTPproveedor000. Sin bypass.
./mvnw -B verify también intentado: falla antes de tests por resolución de
dependencias spring-boot-starter-cache4.0.5/Caffeine3.2.3 en Maven Central
(fallo DNS). No se cambian esas dependencias de otros compañeros ni se dice
suite verde. CI general deberá verificar el head vigente en su entorno.

## Pendiente en Windows/despliegue

Entrada real PowerShell5.1, build completo, proveedores con acceso y clave,
casos API, recuperación y evidencias pobladas. No se puede afirmar entrega F4
cerrada hasta esos casos y la revisión visual014 (historia/panel/móvil/AWS).
Las esperas normales de refresco/cuota producen pendiente, no falso éxito.
