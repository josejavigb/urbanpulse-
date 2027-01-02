# Validación real P5 · Windows · 1 de enero de 2027

Estado posterior: [reanudación real verificada](evidencia-windows-reanudacion-20270101.md).
Las observaciones y pendientes de este primer paquete se conservan como historial.

Refs #243/#441/#450. Evidencia funcional, independiente de Exp2 y de la medición
de arquitectura final #389. No se repiten cargas ni se cambian datos congelados.

## Identidad e integridad

- Aplicación: 960f96cc2a275d55594d46bbb4273867a56d8da9, rama de #441.
- Herramientas: c0f06d982414f108c4e17c27ce25a8ab0bacfd04, árbol limpio comunicado.
- Ejecución: f177b681-1000-488c-8d6c-1d7a37be4958.
- Paquete privado: f177b681-1000-488c-8d6c-1d7a37be4958-1798830991886.tar.gz.
- SHA256: 81c9d13d63f697f672092bf70352c298d76d897a6c50dda5c154339f1e516173.
- Once archivos coinciden con el manifiesto. Los once hashes de herramientas
  corresponden al commit indicado con terminadores CRLF de Windows. No se
  modifica el paquete original ni se publica su configuración privada.

El informe original registra nueve casos superados, uno fallido y ocho pendientes.
Las acreditaciones parciales que siguen no reescriben esos estados.

## Qué acredita el despliegue

| Caso | Evidencia y límite |
|---|---|
| Construcción, arranque y salud | Dockerfiles estándar y tres procesos comprobados por la ejecución; no certifica AWS |
| Observabilidad | Tres destinos UP y métricas de los procesos antes de activar proveedores; esa captura no demuestra un ciclo AEMET posterior |
| Fuentes municipales | Barrios, distritos y paradas persistidos el 01/01 entre 19:04:04 y 19:04:05 UTC; versiones concretas en catalogos-1798830252384.json |
| Contexto remoto | Configuración remota, PostgreSQL externo independiente y contexto con CENTRO HISTORICO/CENTRO; tres fuentes AVAILABLE y vigencia explícita |
| Respuesta meteorológica | weather=null y WEATHER_UNAVAILABLE explícitos: contrato degradado correcto, sin acreditar meteorología poblada |
| Servicio externo caído y recuperado | Alta 201, publicación pendiente, foto anterior intacta y una foto después de recuperar; no había una selección de activo previa |
| Reinicio del backend | Pendiente anterior al reinicio, foto única y drenaje posterior según comprobaciones registradas |
| API paginada de distritos | Once distritos, seis páginas, versión estable; el campo synced=false corresponde a otra comprobación, la copia local |

La extracción municipal valida el uso operativo de estas tres capas en ese
momento. El paquete no contiene sus ficheros originales, hashes de descargas,
fichas de licencia o un callejero de direcciones: no acredita esos extremos.

## Pendientes y defecto de la herramienta

### Readiness durante la caída de PostgreSQL

READINESS_LIVENESS_NOT_OBSERVED significa que el script no observó la pareja de
estados dentro de su ventana; no demuestra que PostgreSQL no se recuperase.
El probe antiguo cortaba curl a 10 s, mientras Hikari usa por defecto 30 s para
adquirir conexión. Además, ocultaba el error del probe al devolver null.

Reproducción real local aislada, con imagen del servicio en caché
sha256:abcd0a7a2fbd6f333b8b6e8715e5904525b82210a81d2263cebafd39a8dbf561:
readiness con 10 s termina con curl28/HTTP000; con 45 s devuelve DOWN/503 en
30,202 s; liveness UP/200 en 0,137 s. Tras volver PostgreSQL, readiness UP/200
en 9,233 s. Ambos contenedores de laboratorio quedan detenidos. Sin proveedores,
credenciales reales ni acceso a Exp2. Es reproducción del mecanismo, no una
repetición del despliegue Windows ni acreditación del SHA de aplicación completo.

Corrección: probe readiness45s, liveness10s, código HTTP/estado/error saneados en
el informe. No cambia Hikari, timeouts del producto ni criterios de salud. La
caída/recuperación del proyecto Windows debe revalidarse; su fallo original se
conserva en el historial y no se convierte retroactivamente en un éxito.

### Distritos

La primera sincronización del backend se programa a PT30S y las siguientes cada
PT1H. Es compatible con que ese primer intento preceda a la primera descarga
municipal, disponible después de arrancar: esperar solo tres minutos no alcanza
el siguiente ciclo. Es explicación del desfase, no prueba de que el consumidor
haya funcionado después. Se separan paginación y sincronización; la reanudación
lee la versión local sin acortar la cadencia ni forzar una actualización.

### AEMET

weather-count solo conserva recentObservations=null al agotarse la espera. No
permite distinguir observaciones antiguas, respuesta sin datos, error HTTP,
autenticación o cuota. No se atribuye una causa sin esas evidencias. La nueva
recogida añade, sin claves ni URLs temporales: ajustes públicos, presencia de
clave como booleano, cantidad/fecha de observaciones, reservas de la última hora,
next_allowed_at y métricas posteriores al intento de refresco. No fuerza llamadas,
amplía antigüedad/distancia ni modifica fotos históricas.

### Selección

nearbyAssets=[] en el punto probado y radio100m explica NO_REAL_CANDIDATE. No es
un error de selección ni autoriza aumentar el radio o inventar un activo. La
conservación de foto sin selección sí está comprobada; la de una selección no.
El diagnóstico ofrece una parada pública del catálogo real para preparar una
comprobación visual/funcional posterior. Reanudar no añade altas a las tres ya
creadas. No se rellenan las fotos previas al aparecer observaciones nuevas.

## Próxima comprobación mínima

Reanudar con las mismas rutas/estado y herramientas corregidas, conservando el
paquete anterior. No reconstruye casos de alta ya completados ni repite reinicios
superados; revalida salud actual y los pendientes/fallo, archiva un paquete nuevo.
Revisar el diagnóstico AEMET y la versión local de distritos antes de pedir otra
descarga al usuario. Si sigue sin candidato, una incidencia funcional desde la UI
en una parada real permitirá comprobar selección; historia/móvil/panel siguen
requiriendo la revisión humana indicada en el plan. No se acredita AWS aquí.

## RF04/#335

La red municipal funciona desde Windows para barrios/distritos/paradas. Ninguna
de esas capas sustenta una dirección postal normalizada: no se convierte el
nombre de un barrio o parada en calle/número. Falta la ficha/recurso oficial de
portales o vías/tramos, campos, CRS, licencia, fecha y hash. La consulta del catálogo
desde este entorno sigue bloqueada en CONNECT403 de pasarela, sin llegar al
proveedor. ADR-0017 y ADR-0029 están aceptados; ADR-0030 y spec/plan011 siguen
pendientes para RF04, sin implementar contratos no aprobados.
