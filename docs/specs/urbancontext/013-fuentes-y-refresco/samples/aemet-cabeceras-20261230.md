# Evidencia AEMET · cabeceras reales

Comprobación de Juanjo,30/12/2026 a12:40:17 Europe/Madrid(CET,UTC+1),
equivalente a11:40:17Z. Operación pública de observación convencional6175X,
Rincón de la Victoria. Comunicada por el responsable; no descarga de este entorno.

| Fase | HTTP | Media type | Charset declarado | Bytes | JSON/UTF8 válidos | Solo ASCII | encodingAgreement |
|---|---:|---|---|---:|---|---|---|
| Operación |200|application/json|UTF-8|1000|sí/sí|sí|true|
| Datos |200|text/plain|ISO-8859-15|3014|sí/sí|sí|true|
| Metadatos |200|application/json|UTF-8|9592|sí/sí|no|true|

SHA256 de los bytes de datos:
`cb0ce9326e97033cb668efd089c904f9e5f3f18e6a8cfb0218ae7b6056e1eff0`.
SHA256 de los bytes de metadatos:
`52680e8cd3b076119e08c9d76bf294934bbf450d825422096d625518f6805874`.

No se recibieron/versionaron clave, sobre, URLs temporales ni cuerpos nuevos.
Las muestras originales26/12 permanecen intactas. En datos solo ASCII, igualdad
de decodificación no demuestra que los bytes noASCII sean UTF8: se respeta
ISO-8859-15 declarado y se comprueba con fixtures **sintéticas** «Rincón €».
Los metadatos reales sí contienen noASCII y su declaración es UTF8.

Contrato acotado: JSON application/json o application/*+json en UTF8 (si no hay
charset, UTF8 por defecto); únicamente fase datos permite además text/plain
con charset ISO-8859-15 explícito. No text/plain sin charset/UTF8, HTML, binario
ni texto plano en operación/metadatos. Decodificación estricta sin reemplazos;
JSON debe ser array(datos)/objeto(metadatos). Límites se aplican sobre bytes
originales; hashes también, sin recodificar ni alterar procedencia. No cambian
TLS/allowlist/redirects, clave solo en operación, presupuestos ni reintentos.
