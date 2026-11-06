# Raíces públicas para el importador municipal

`municipal-fnmt.pem` contiene las dos raíces públicas FNMT del almacén Mozilla distribuido por `ca-certificates` del sistema de trabajo. Se han copiado sin modificar desde:

- `/usr/share/ca-certificates/mozilla/AC_RAIZ_FNMT-RCM.crt`
- `/usr/share/ca-certificates/mozilla/AC_RAIZ_FNMT-RCM_SERVIDORES_SEGUROS.crt`

Referencia de la entidad emisora para contrastar/rotar: https://www.sede.fnmt.gob.es/descargas/certificados-raiz-de-la-fnmt . No se descargó una cadena del servidor municipal desde este entorno bloqueado, ni se confía en un certificado capturado sin verificar.

| Raíz | Huella SHA-256 del certificado DER | Caducidad |
|---|---|---|
| AC RAIZ FNMT-RCM | `ebc5570c29018c4d67b1aa127baf12f703b4611ebc17b7dab5573894179b93fa` | 2030-01-01 |
| AC RAIZ FNMT-RCM SERVIDORES SEGUROS | `554153b13d2cf9ddb753bfbe1a4e0ae08d0aa4187058fe60a2b862b2e4b87bcb` | 2043-12-20 |

No hay claves privadas en estos recursos de producción. Spring Boot carga el PEM como truststore del bundle `municipal`; solo lo consume MunicipalSourceClient. La configuración global y las conexiones de otros módulos no se modifican. El test MunicipalSslBundleTest carga la configuración real, comprueba ambas huellas, firma propia, vigencia, uso como CA y ausencia de keystore privado.

Al renovar raíces, obtenerlas del emisor/distribución de confianza y contrastar su huella por un canal independiente. No usar `trust-all`, desactivar hostname verification ni importar el certificado hoja para evitar revisar una cadena fallida.

El fichero PKCS12 en `src/test/resources/urbancontext/localhost-test.p12` es una identidad ficticia de localhost, generada con keytool y contraseña pública `test-only-password`, exclusivamente para levantar el servidor HTTPS de la regresión. No forma parte del JAR de producción y no identifica ningún servicio real.
