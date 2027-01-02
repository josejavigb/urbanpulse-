# AEMET: fallo de ingesta y diagnóstico acotado · 02/01/2027

Refs #243; corrección técnica dentro de la observabilidad del plan013 aprobado.
No modifica DTO, esquema, proveedor, claves, estaciones, timeouts, reintentos,
cadencia, retención, presupuesto, TLS, redirecciones ni reglas de elegibilidad.

## Evidencia recibida y límites

Paquete privado f177b681-1000-488c-8d6c-1d7a37be4958-1798856383813.tar.gz,
SHA256f040514b4a36d20abfb4c8f00265dac473a2dfa8a42f7047a7ae6eff6ce239e7.
Tres archivos/manifiesto verificados. Aplicación960f96cc, herramientasc37e40cf,
misma ejecución de los paquetes anteriores. No se repiten ni alteran sus éxitos.

A las02:19:41UTC, HEAD público desde el contenedor:200, salida curl0,
DNS0,047832s, conexión0,066709s, TLS0,100774s, total0,120352s y verificaciónTLS0.
Esto demuestra conectividad de curl a la raíz pública, no el truststore de Java,
el endpoint autenticado o la lectura de datos/metadatos. No prueba clave válida.

La BD tiene cero observaciones totales/recientes y dos llamadas reservadas de
seis en la última hora. next_allowed_at=03:06:25UTC, sin reserva de ejecución
activa. No es un filtro de antigüedad sobre observaciones ya guardadas. No se ha
agotado el presupuesto local, pero no se excluye una respuesta429 del proveedor.
Los gauges/contadores en memoria se reiniciaron al parar/arrancar el servicio;
SKIPPED y NaN no invalidan los catálogos municipales persistidos ni sustituyen
los cuatroFAILED del paquete anterior. No se deduce el estado del circuito por
el número ordinal sin la correspondencia de su versión.

## Defecto confirmado del diagnóstico del producto

AemetClient saneaba la excepción eliminando causas y solo conservaba status0
para transporte/validación/presupuesto. El coordinador devolvía FAILED y el log
no identificaba ni fase ni categoría. Esa pérdida de información impide atribuir
con seguridad los fallos a timeout, TLS, autenticación, MIME o JSON. El paquete
no permite declarar una causa raíz concreta de la ingesta ni afirmar su arreglo.

La corrección clasifica antes de descartar la causa, conserva su política de
reintento y emite una sola línea al terminar un fetch fallido:

`AEMET failure phase=OPERATION reason=READ_TIMEOUT status=0`

Es un ejemplo de formato, NO un resultado del despliegue. FasesOPERATION/DATA/
METADATA yCONFIGURATION; categorías cerradas HTTP_STATUS,PROVIDER_STATUS,TLS,
CONNECT_TIMEOUT,READ_TIMEOUT,DNS,CONNECTION,IO,CLIENT,CONTENT_TYPE,RESPONSE_SIZE,
JSON,DESTINATION,BUDGET,CIRCUIT_OPEN yCONFIGURATION. El estado registrado se acota
a100–599 o0. Nunca se registra Throwable, su causa/mensaje, URI, cabeceras,
cuerpo, clave o URLs temporales. No añade una llamada ni un reintento.

## Pruebas

Regresiones @Tag("regression"): ausencia de diagnóstico en operación con timeout
y MIME incorrecto de metadatos (rojo2/22 antes del arreglo); conservación de
CONNECT_TIMEOUT al envolver ConnectException (rojo1/23 y luego verde). Se
comprueban TLS,403 en descarga, un solo log tras503/reintento, ausencia de clave,
cuerpo y URL temporal, y las reservas/comportamiento anteriores permanecen.

JDK17 contenedorizado, dependencias existentes en modo offline:
`./mvnw -o -B -f services/external-data/pom.xml verify` →185tests,0fallos,
0errores,0omitidos; incluye PostgreSQL16 real con Testcontainers y empaquetado.
Las respuestas de proveedor de esos tests son dobles, no nuevas pruebas AEMET.
No se ejecuta una carga ni se solicita una clave real desde aquí.

## Próximo paso: el ciclo normal del cliente real

1. Revisión e integración/despliegue identificados del servicio corregido. No
   basta actualizar las herramientas de #450: la línea nueva procede de Java.
   No sobrescribir .env, volúmenes o evidencias ni introducir el cambio en Exp2.
2. Conservar configuración y esperar next_allowed_at y el ciclo normal. No
   reiniciar para saltarse la pausa ni repetir el checker de cabeceras ya probado.
3. Recoger solo las líneas acotadas siguientes. No compartir logs completos.
   El nombre corresponde exclusivamente al proyecto P5 aislado ya validado.

Desde Git Bash, una vez desplegado el código corregido:

```bash
docker inspect --type container --format '{{.Name}} {{.Config.Image}} {{.Image}}' urbanpulse-p5-final-external-data-service &&
docker logs --since 2h urbanpulse-p5-final-external-data-service 2>&1 |
node -e 'let s="";process.stdin.on("data",d=>s=(s+d).slice(-4194304));process.stdin.on("end",()=>{let n=0;for(const m of s.matchAll(/AEMET failure phase=(OPERATION|DATA|METADATA|CONFIGURATION) reason=(HTTP_STATUS|PROVIDER_STATUS|CONTENT_TYPE|RESPONSE_SIZE|TLS|CONNECT_TIMEOUT|READ_TIMEOUT|DNS|CONNECTION|IO|CLIENT|JSON|DESTINATION|BUDGET|CIRCUIT_OPEN|CONFIGURATION) status=([0-9]{1,3})\b/g)){console.log(JSON.stringify({phase:m[1],reason:m[2],status:Number(m[3])}));n++;}if(!n)console.log("SIN_DIAGNOSTICO_NUEVO: comprobar version/ciclo; no equivale a exito");});'
```

No imprime los mensajes originales; el resultado solo contiene vocabulario
controlado. No genera tráfico al proveedor. Con reason/phase/status se corrige
el defecto específico que revele la ejecución, sin subir límites por suposición:
TLS exige revisar confianza,401/403 la credencial privada,429 la pausa; CONTENT_TYPE/
JSON exige contrastar el contrato real. Ninguna de esas causas está acreditada
todavía. Un timeout observado no autoriza automáticamente ampliarlo.

## Cómo acreditar meteorología real cuando funcione la ingesta

Sin nueva batería ni HEAD, leer la BD del proyecto aislado:

```bash
docker exec urbanpulse-p5-final-external-data-db sh -c 'exec psql -X -v ON_ERROR_STOP=1 -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "$1"' -- "select station_id,count(*),max(observed_at),max(ingested_at),count(*) filter(where observed_at>now()-interval '6 hours' and observed_at<=now()) from weather_observations group by station_id;"
```

Guardar UTC, SHA/imagen, estado del refresco y este agregado. Confirmar
observaciones reales de6175X; una tabla vacía no acredita ingesta. Cuando haya
una observación elegible, crear solo una incidencia funcional nueva en un punto
real de Málaga y abrir su contexto como operador: estación/observedAt anterior
al reporte, antigüedad≤6h, distancia≤25km, unidades, atribuciónAEMET y huellas de
datos/metadatos. Campos opcionales ausentes no se sustituyen por cero.

Las fotos anteriores (incluida la incidencia4 seleccionada) siguen inmutables:
no rellenarlas ni repetir su conservación. Si los datos existen pero no cumplen
fecha/distancia, la ausencia explícita es correcta, pero no acredita weather
poblado. Conservar evidencia saneada del nuevo contexto y una captura legible
en escritorio/móvil. Nunca guardar la clave o el sobre con URLs temporales.
