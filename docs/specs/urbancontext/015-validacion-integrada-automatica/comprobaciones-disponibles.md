# Comprobaciones disponibles antes de automatizar

Estos hechos no acreditan el recorrido integrado ni fuentes descargadas aquí.

- #441/head960f96cc:7/7 pruebas de configuración Compose correctas al actualizar
  develop. No se repiten por cambiar solo esta documentación.
- Recuperación real aislada sin proveedores ya documentada en014: readiness503
  con BD caída, liveness200, recuperación sin reiniciar servicio. No se repite
  sobre el mismo código ni se confunde con foto/recibo poblados.
- Nuevo intento de build Dockerfile estándar desde #441: se obtiene la imagen
  base y falla dependency:go-offline al descargar Maven3.9.11 desde
  repo.maven.apache.org. No hay build completo ni arranque integrado acreditado;
  no se ha sustituido la imagen para presentar éxito.
- Nueva consulta de la URL oficial de distritos: curl56, CONNECT de pasarela403,
  código HTTP del proveedor000. El rechazo no procede del Ayuntamiento. No se
  descarga un fichero alternativo ni se interpreta el cuerpo del proxy como dato.
- AEMET: sin clave privada en este entorno. Se conserva evidencia real previa
  de Juanjo del30/12 para MIME/codificación; no se repite ni se extrapola a un
  refresco actual o contexto de una incidencia que no se ha ejecutado.

Las pruebas Node/HTTP simuladas se usarán para comprobar la herramienta; no
son evidencia de fuentes reales. Windows queda encargado de la clave local,
acceso a proveedores/build si aquí está bloqueado y revisión visual. No se han
ejecutado cargas, alterado Exp2 ni activado proveedores en contenedores.
