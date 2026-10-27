# Probar el mapa conectado de P5

Esta rama combina como dependencias las ocho entregas previas P5 y P1 #66, sin
haber fusionado sus PR en develop/main. Los commits propios de esta entrega no
cambian código de otros bloques. El contrato de seguridad consume su API pública.

## Arranque

1. Iniciar PostgreSQL y backend según `docs/deployment.md`, con JWT_SECRET y perfil dev.
2. En frontend: `npm ci` y `npm run dev:urban-context`.
3. Abrir http://localhost:5173/urban-context-live.html. La vista inicial es Málaga,
   coordenadas 36.7213, -4.4214, sin marcadores de incidencias inventadas.
4. Obtener una sesión de operador mediante el login existente de P1, por ejemplo
   desde Swagger. En dev existe operador@urbanpulse.dev con las credenciales de
   desarrollo documentadas por P1. P5 no implementa otro login.
5. Usar el id de una incidencia creada por la API existente y su token de operador.
   El token se introduce como contraseña y solo permanece en memoria; cambiar
   consulta o recargar la página lo descarta. No ponerlo en la URL ni guardarlo.
6. Consultar el contexto, revisar barrio/distrito, calidad y fuentes. Si el evento
   sigue pendiente, usar Actualizar contexto. Un 404 de contexto no certifica que
   exista la incidencia; puede ser pendiente o no tener fotografía.
7. Elegir explícitamente un candidato para persistir la asociación. Una consulta
   posterior muestra la selección confirmada por backend. Tras un conflicto se
   actualiza la fotografía y se requiere revisar antes de volver a elegir.

La entrada es aislada de P5: no cambia App.tsx, el login ni la navegación ajenos.
El componente ConnectedUrbanContext recibe incidentId y token para reutilizarlo
posteriormente desde el contenedor de sesión del equipo.

## Preview y build

- `/urban-context.html`: preview sintética, sin consultas ni guardados de backend.
- `/urban-context-live.html`: consulta real de P5 por `/api`, proxy local al puerto 8080.
- `npm run build:urban-context`: genera ambas entradas en dist/urban-context.
- Producción requiere servir `/api` bajo el mismo origen; no se ha desplegado el producto.

## Contrato y pruebas

OpenAPI P5 se genera desde `/v3/api-docs`; la instantánea acotada está en esta
carpeta. UrbanContextOpenApiTest compara su contenido y permite regenerar con
`./mvnw -Dtest=UrbanContextOpenApiTest -DupdateSnapshot=true test`.
No sustituye el contrato general pendiente en P1 #39.

`npm run generate:urban-context` genera los tipos desde esa instantánea mediante
openapi-typescript 7.13.0 aislado; no se rebaja el TypeScript 6 del proyecto.
CI comprueba que no queden diferencias en tipos generados.

## Evidencia y límites de datos reales

Chromium con JWT real de P1, backend y PostgreSQL locales: escritorio 1440 px y
móvil 360 px; consulta, dos marcadores, asociación persistida, botón Ver Málaga,
sin errores JavaScript, sin desbordamiento ni tokens en almacenamiento o URL.
Las capturas incluyen un activo **sintético de prueba** en una base desechable;
no son prueba de una importación municipal real.

En el navegador se bloqueó deliberadamente la descarga de teselas para verificar
la alternativa de coordenadas y lista. No se afirma que las capturas muestren un
mapa base descargado. Para verificar datos reales hacen falta acceso a
`datosabiertos.malaga.eu` y a `a.tile.openstreetmap.org`,
`b.tile.openstreetmap.org`, `c.tile.openstreetmap.org`.

La importación real sigue desactivada por defecto. Seguir fuentes-municipales.md
antes de activarla: confirmar campos, CRS y puntos conocidos con ficheros reales.
No cargar fixtures de tests en una base de producto. No se implementan mapa de
búsqueda RF08, selector de alta P2, meteorología, geocodificador ni RF25.
