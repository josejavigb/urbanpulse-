# Selección conservada · Windows · 02/01/2027

Refs #243/#450. Completa el caso pendiente de selección de la
[reanudación anterior](evidencia-windows-reanudacion-20270101.md), sin repetir BD,
distritos, altas o reinicios del backend ya acreditados.

## Integridad

Paquete privado f177b681-1000-488c-8d6c-1d7a37be4958-1798855846385.tar.gz,
SHA256c19875410c7c63838d48c8b4c082d8dde195a2b404427cda355601012c3e0aae.
Tres archivos del manifiesto verificados; once hashes de herramientas concuerdan
con c37e40cf y CRLF de Windows. Aplicación960f96cc, misma ejecución y estado;
toolDirty=false. Scanner sin coincidencias, sin publicar originales privados.

## Resultado real

- Incidencia4, activo BUS_STOPS/10003 (Puerto), seleccionado previamente por el
  usuario. El script no crea reportes ni cambia la selección por API.
- beforeHash=duringHash=afterHash:
  eebec497962d4c52eda959b25254ff962ff9f0609e26bed0288ddf9eae89dd05.
- Una foto confirmada en urban_contexts para la incidencia.
- Al recuperar el servicio aparecen dos curl7 transitorios de conexión y después
  readiness200/UP a las02:10:45UTC; no se interpretan como fallo definitivo.
- Caso superado02:10:46UTC. Se conservan en history los dos NO_REAL_CANDIDATE
  anteriores, referidos al punto original, sin alterar sus fotos.
- Reporte acumulado: trece superados, cero fallidos actuales y seis pendientes.

Esto acredita la conservación del contexto seleccionado durante esa caída y
recuperación del servicio. No acredita todavía historia al unir/separar, UI móvil,
panel0/1/N ni AWS. Tampoco acredita weather poblado o causa raíz de AEMET.

## AEMET sigue sin diagnóstico nuevo en este paquete

Los tres archivos son report.json, report.md y seleccion-conservada. No contiene
diagnostico-fuentes ni publicNetwork, por lo que no se vuelve a inferir una causa
desde la información antigua. Si ya se ejecutó --diagnostics-only, enviar su
paquete distinto existente; no repetir la conexión. Si no, ejecutar solo ese modo
con c37e40cf, que tiene CI completa verde, sin actualizar herramientas para este
cambio meramente documental. No lanzar de nuevo la batería completa.

Pendientes registrados: aemet_ingesta, historia_visual, panel_distritos_0_1_N,
ui_movil, aws y proveedor_caido (sin fallo de proveedor provocado por la CLI).
Las últimas condiciones y responsabilidades siguen en cierre-entrega.md de014.
No se cierran #243 ni RF04/#335 por esta evidencia parcial.
