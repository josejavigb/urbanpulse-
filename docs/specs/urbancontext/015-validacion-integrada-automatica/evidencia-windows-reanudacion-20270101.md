# Reanudación real P5 · Windows · 01/01/2027

Actualización posterior: [selección real conservada02/01](evidencia-seleccion-windows-20270102.md).
La prueba pendiente de selección de este corte ya está acreditada allí; las cifras
y observaciones de este paquete anterior se conservan como historial.

Actualiza el [primer análisis](evidencia-windows-20270101.md), sin alterar ninguno
de los dos paquetes. Refs #243/#450. Exp2 y sus resultados permanecen separados.

## Integridad y resultados acreditados

Paquete privado f177b681-1000-488c-8d6c-1d7a37be4958-1798846312156.tar.gz,
SHA256bb2d2d00351c4667f4b65f25ea26ebbd1ab74b73b47d81211187dd1a2cba5af7.
Ocho archivos del manifiesto verificados; once hashes de herramientas concuerdan
con6cd9d164 y CRLF de Windows. Misma aplicación960f96cc y misma ejecución/estado.
El scanner de secretos no encuentra coincidencias; no equivale a certificar toda
la privacidad del repositorio. Reporte: doce superados, cero fallidos actuales y
siete pendientes. El fallo previo de BD permanece en history.

- PostgreSQL externo: readiness503/DOWN, liveness200/UP y recuperación200/UP.
  Tres recibos y tres eventId distintos antes y después (`3|3`); foto previa
  conservada según la comprobación. No se repite este caso para cerrar selección.
- Distritos: once entradas en seis páginas; versión externa y local idénticas
  (`1cc23c64-f81e-4a8e-bde5-961a7f9c5fa0`). Paginación y sincronización acreditadas.
- Conserva sin repetir los éxitos de build, fuentes, contexto, observabilidad,
  recuperación del servicio y reinicio del backend del primer paquete.

## Catálogos municipales persistidos

| Fuente | Entradas | content_hash persistido |
|---|---:|---|
| Barrios | 419 | 60886bb3af8334cb967ef14032c092e3fbb939478d91528dff4038b429a0cedc |
| Distritos | 11 | 783fc05774f3602da85d359b9436acecc35b8a2bae29ce06c079684c46fbd8ac |
| Paradas | 1124 | eedc86312a633c5f22af8ab901c6d339130b4e6efe0c5afe30e95f4961f5d0a4 |

Son huellas declaradas por el catálogo persistido; el paquete no contiene las
descargas originales para recalcular aquí sus hashes. Las fechas verificadas
siguen siendo19:04UTC. NaN en los gauges de último éxito municipal del proceso
reiniciado no elimina las copias persistidas ni prueba una descarga fallida nueva.
No son una capa de portales/vías: RF04/#335 sigue necesitando su fuente específica.

## AEMET: qué explica el pendiente y qué no se conoce

Diagnóstico23:31:04UTC: proveedor activado, clave presente (solo booleano), estación
6175X, PT1H y presupuesto6. Cero observaciones totales y recientes, sin fecha de
ingesta. Cuatro ciclos FAILED,251 SKIPPED,47,192s acumulados de ciclos fallidos,
cero filas rechazadas contabilizadas. Solo dos llamadas reservadas en la última
hora. next_allowed_at=02/01/2027T00:05:19.573916Z, sin lease activo.

La falta de weather procede de no haber persistido ninguna observación tras
ciclos fallidos, no de un simple filtro de antigüedad sobre filas existentes.
El presupuesto local no está agotado; SKIPPED refleja la pausa/cadencia, no251
fallos HTTP. No se puede descartar una cuota del proveedor por este contador.
El valor numérico2 del circuito se conserva sin deducir una causa de transporte.
Los tiempos son compatibles con fallos/reintentos acotados, pero no identifican
un timeout, TLS,401/403/429, MIME/JSON o validación concreta. El cliente sanea las
excepciones y el paquete no trae fase/estado HTTP; no se inventa una causa raíz.

Siguiente evidencia mínima: modo `--diagnostics-only`, sin build/arranque/altas,
sin reintentos de pruebas ya acreditadas, sin cambiar proveedor o su cuota.
Recoge agregados actuales y un HEAD de la raíz pública https://opendata.aemet.es/
desde el contenedor. Sin clave, operación autenticada, URL temporal, redirecciones
ni relajación TLS. Distingue salida curl, HTTP y tiempos de DNS/conexión/TLS/total.
Este curl no verifica el truststore de Java ni el contrato autenticado. Si la raíz
responde, todavía hará falta identificar la fase fallida del cliente; no autoriza
elevar timeouts/cuota ni relanzar ciclos a ciegas. No repetir la batería completa.

## Selección y revisión visual: pasos mínimos

Preferible completar AEMET antes de crear la incidencia siguiente, para poder
comprobar weather y selección con una sola alta nueva. No se rellenan las tres
fotos antiguas ni se cambian sus puntos.

1. Abrir http://localhost:18173 y entrar como ciudadano de desarrollo. En
   `/incidents/new`, crear una incidencia funcional con categoría activa y los
   campos Latitud36.716484, Longitud-4.4204826. Es la parada real «Puerto»,
   externalId10003, del catálogo descargado; no una fixture o dirección postal.
2. Guardar el id de la URL del detalle. Entrar como operador y abrir ese mismo
   `/incidents/ID`. Esperar el contexto y pulsar «Asociar Puerto» si figura en
   candidatos. Comprobar «Activo asociado». Si no aparece, conservar evidencia
   del contexto: no aumentar el radio ni escoger otro id inventado.
3. En herramientas, ejecutar `node scripts/validation/p5/cli.mjs --check-selection ID`.
   Solo comprueba ese caso pendiente: toma una foto base ya seleccionada, detiene
   y recupera el servicio propio, compara hashes antes/durante/después y exige
   una foto. No crea reportes ni cambia selección por API; no repite caída de BD,
   reinicio del backend, ingesta ni casos anteriores. Recupera el servicio incluso
   si falla; la foto base de reanudación nunca se sobrescribe silenciosamente.
4. Refrescar el detalle y comprobar asociación, barrio/distrito, procedencia y
   radio. Capturas de escritorio y viewport375px, sin tokens/claves ni datos
   personales. Verificar legibilidad, foco/teclado y mapa Leaflet/atribución.
5. Weather: si existe observación elegible, comprobar estación/fecha/unidades/
   atribuciónAEMET; si falta, comprobar explicación explícita. Ausencia correcta
   no se marca como integración poblada.

Historia al unir/separar requiere el recorrido coordinado de014; la unión desde
la bandeja llega en #451, todavía pendiente de integración en este corte. No se
certifica desde P5 un cambio de otro bloque ni se hacen merges para desbloquearlo.
El panel0/1/N se valida con Javier sobre datos que tengan realmente esos conjuntos;
tener11distritos sincronizados no acredita la proyección ni la UI del panel.
AWS y #389 requieren el despliegue/tag y la campaña común de Nacho, no otra Exp2.

## Estado de cierre

Quedan AEMET integrado poblado o causa externa acreditada, selección e historia/
UI, recorrido de panel, despliegue/medición final y RF04 con fuente/ADR0030 y
spec/plan aprobados. ADR0017/0029,013/#402,014/#434 y sincronización/paginación/BD
ya no son bloqueos. #441/#450 y el informe Exp2/#449 conservan revisión humana
y CI propias; este documento no cierra sus issues automáticamente.
