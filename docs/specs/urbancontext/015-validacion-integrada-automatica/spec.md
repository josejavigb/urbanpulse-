---
estado: aprobada
modulo: urbancontext
rf: [RF21, RF22, RF23, RF24, RF26]
autor: Juanjo
fecha: 2027-01-01
---

# 015 · Validación integrada automática de P5

Refs #243, plan014/paso6 y #441. Herramienta operativa solicitada por Juanjo,
no otro producto, contrato, microservicio, campaña k6 ni tecnología.

## Objetivo

Una orden desde Git Bash prepara un worktree y stack dedicados y valida el
recorrido existente; solo requiere clave AEMET privada y revisión visual final.
Generar evidencia contrastable, sin confundir fixtures con fuentes reales.

## Alcance

- CLI Node22 y entrada PowerShell5.1 existentes en Windows; sin dependencias
  nuevas. Preparar/ejecutar/recoger/reanudar, proyecto urbanpulse-p5-final.
- Reutilizar overlay y casosV1–V9 de014/#441. SHA de aplicación fijado en la
  invocación/manifiesto, comprobado limpio; nunca mover ramas/tags existentes.
- Configuración ignorada con claves distintas, RS256 mediante helper existente.
  Proveedores apagados inicialmente. Clave AEMET mediante Read-Host -AsSecureString,
  sin argumento de proceso, historial, salida, logs ni evidencias. Archivo privado
  local necesario para Compose; no registrar sobres o URLs firmadas.
- Construcción serial y arranque, salud/readiness/liveness, destinos Prometheus,
  catálogos reales con hash/versión y weather elegible o ausencia explícita.
- Autenticación real por API con cuentas dev del stack dedicado. JWT solo en
  memoria; categorías obtenidas por API. Crear un número acotado de incidencias
  funcionales, con identificador de ejecución y puntos de prueba Málaga, no cargas.
- Caída/arranque de servicio, BD externa y backend solo del proyecto propio,
  según014. Verificar alta desacoplada, foto anterior conservada, recuperación,
  evento/recibo/foto únicos y selección intacta cuando se haya seleccionado.
- Unicidad se refiere a entrega/recibo/foto de contexto. No declarar que se ha
  probado el algoritmo de detección de incidencias duplicadas de otros bloques.
- Consultas SQL agregadas de solo lectura y contratos existentes. No borrar
  publicaciones, insertar fixtures, recalcular fotos ni invocar replay genérico
  para sortear D-UC7. No escribir entidades de otros módulos.
- Archivo privado independiente en E:, manifiestos SHA256, JSON y Markdown
  por caso: superado/fallido/pendiente, esperado/observado, UTC y motivo.
- UI móvil, fotografías históricas al unir/separar, atribución legible y panel
  distritos0/1/N quedan en checklist visual; no introducir Playwright/dependencias.

Fuera: Exp2, nuevos perfiles/cuotas, cambios de aplicación, API, esquema, índices,
AWS automático, certificados inseguros, proxy alternativo, tareas programadas.

## Criterios de aceptación

1. Dado un directorio con trabajo o un recurso ajeno, cuando prepara, entonces
   se detiene sin sobrescribir; solo crea un worktree dedicado nuevo y verifica
   nombres/proyecto/volúmenes/puertos antes de construir o detener servicios.
2. Dada la clave introducida en secreto, cuando prepara o registra un error,
   entonces ningún paquete/log/manifiesto/argumento contiene clave, JWT, URL
   temporal, cuerpo sensible ni configuración completa. Sin clave, AEMET pendiente.
3. Dada infraestructura disponible, cuando ejecuta, entonces acredita construcción,
   salud y configuración remota; un error Docker bloquea casos dependientes.
4. Dadas fuentes accesibles, cuando refresca, entonces usa solo extracción normal
   del servicio y conserva límites6h/25km/PT1H,6llamadas/h,P7D y municipal15min
   tras fallo. Falta de copia por403/TLS/404 queda pendiente/fallido justificado,
   nunca fuente simulada ni falso éxito. Las esperas tienen timeout y checkpoint.
5. Dadas cuentas dev del propio stack, cuando crea por API, entonces comprueba
   201 y contexto por rol permitido, recibo/foto y procedencia reales; compara
   evidencia antes/después, sin llamar repositorios o editar datos ajenos.
6. Dada una entrega pendiente real, cuando detiene/recupera un servicio propio,
   entonces verifica persistencia/entrega única y drenaje, sin inventar pruebas
   si no se produjo la condición. La indisponibilidad provocada se distingue
   de un fallo del proveedor y del estado normal.
7. Dada interrupción, cuando reanuda, entonces conserva casos y evidencias,
   comprueba identidad y recursos propios y reconcilia una alta incierta antes
   de repetirla. Sin evidencia concluyente, pendiente de revisión; no crear otra
   incidencia ni cambiar un resultado fallido silenciosamente.
8. Dada la recogida, cuando sella el paquete, entonces verifica copias/hashes,
   rechaza secretos y nunca sube automáticamente. Un caso no ejecutado/visual
   no se convierte en superado. No se certifican AWS ni todos los RF solo porUP.

## Contrato, eventos y datos

Sin nuevos endpoints/DTO/eventos/tablas/migraciones. Consumir los contratos
OpenAPI vigentes del SHA validado (auth, categorías, incidencias y contexto) y
API interna013/014. La herramienta provoca los eventos normales de altas de
prueba; no altera su identidad ni publica transportes paralelos.

## Impacto y supuestos

- [CONFIRMADO] Usuario solicita automatización y pruebas locales; spec/plan015
  aprobados expresamente por Juanjo en la conversación antes de implementar.
- [CONFIRMADO] 014 y ADR0017 aceptados; #441 suministra overlay, su revisión
  de código sigue siendo independiente de aprobar este diseño.
- [CONFIRMADO] Sin tecnologías nuevas ni cambios en módulos compartidos.
- [INFERIDO] Node22/Git Bash/PowerShell/Docker ya instalados; preflight comprobará
  disponibilidad en vez de instalar, cambiar recursos o modificar el sistema.
- [CONFIRMADO] Sin credencial no se valida AEMET; caída de red no se elude.

## Preguntas abiertas

Ninguna de arquitectura/contrato; aprobación expresa de Juanjo registrada. Las fuentes
inaccesibles y credenciales ausentes son estados operativos, no acuerdos implícitos.
