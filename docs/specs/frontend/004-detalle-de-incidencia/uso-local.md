# Probar el detalle de P5

Base P1 #126 integrada. Backend con perfil dev y JWT_SECRET según docs/development.md;
PostgreSQL en Docker. En frontend: npm ci && npm run dev.

1. Crear una incidencia mediante el formulario de P2 cuando esté integrado, o por
   Swagger POST /api/v1/incidents con el token ciudadano. Guardar su id.
2. Abrir /incidents/{id}. Si no hay sesión, el login común de P1 recuerda la ruta.
   Usuarios dev: ciudadano@urbanpulse.dev, operador@urbanpulse.dev,
   tecnico@urbanpulse.dev y admin@urbanpulse.dev; contraseña urbanpulse-dev.
3. Revisar datos, categoría, estado, prioridad (puede no estar asignada), ubicación,
   historial y comentarios. Los actores salen como Tú/Persona que reportó/Personal/
   Sistema, sin inventar nombres ni roles que no están en el contrato.
4. Como dueño, operador o técnico, añadir comentario y evidencia JPEG/PNG/MP4 de
   hasta 20 MB. Recargar: ambos persisten. ADMIN y estados CLOSED/REJECTED solo leen.
5. Como operador, revisar contexto urbano y elegir explícitamente un candidato.
   Los otros roles no consultan ese endpoint protegido. Una base sin importación
   válida muestra fuentes no disponibles; no se inventa barrio ni distrito.
6. Probar errores/reintentos, cursores, cambio de incidencia y cierre de sesión.
   Fotos descargadas con fetchBlob; nunca se pone el JWT en la URL.

## P3: siguiente integración, sin copiar componentes

#131 aporta StaffActionPanel y ReopenAction. Mientras no esté en develop no se
importa su rama ni se muestran botones simulados de gestión. IncidentDetailPage
admite renderActions(incident, reload); reload vuelve a pedir la incidencia y
remonta historial, comentarios y adjuntos, conservando montado el panel de acciones.
Al montar P3, no retirar inmediatamente ReopenAction al salir de RESOLVED, o mantener
un aviso propio: su confirmación debe seguir visible, tal como advierte #131.
Usar priority ?? undefined para una incidencia aún sin prioridad.

## Evidencia

- 147 pruebas UI completas, 22 ficheros; 41 pruebas nuevas sobre la base de 106.
- npm run lint, npm run build y npm run build:urban-context correctos.
- npm run test:urban-context: 27 pruebas correctas, incluidas en la suite general.
- Backend sin cambios: 1323 pruebas, 0 fallos/errores/omitidas; BUILD SUCCESS.
- Regresión de prioridad nula roja antes y verde después del arreglo propio.
- Chromium contra JAR y PostgreSQL desechable: login real P1, alta y consulta P2,
  historial real P3, comentario/subida de PNG y selección contextual P5 auditada;
  recarga conserva datos. Capturas 360/1440, sin errores JS ni overflow.
- Fotos decodificadas (naturalWidth > 0), object URLs; no mocks de la API en esa
  comprobación de navegador. Fixtures explícitamente sintéticas en BD de pruebas.
- Teselas abortadas deliberadamente: valida el fallback, no la descarga real de
  OSM. Datos municipales/teselas reales siguen pendientes; importación desactivada.

Capturas de preparación (063b590): screenshots/citizen-mobile.png y
operator-desktop.png. Preceden a la revisión de etiquetas y recarga; las regresiones
de esa revisión se verifican por separado en IncidentDetailPage.test.tsx.
