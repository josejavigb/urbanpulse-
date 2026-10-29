# Probar la preparación del mapa conectado de P5

Esta rama parte de develop 7338e41. Adapta código propio de #90 a los permisos,
auditoría y contrato comunes ya integrados. No incluye ni sustituye #82/#85;
no es todavía una entrega definitiva integrada.

## Arranque

1. Iniciar PostgreSQL y backend según docs/deployment.md, con JWT_SECRET y perfil dev.
2. En frontend: npm ci y npm run dev:urban-context.
3. Abrir http://localhost:5173/urban-context-live.html: vista de Málaga
   (36.7213,-4.4214), sin marcadores inventados antes de consultar.
4. Obtener un token de operador mediante el login existente de P1 (Swagger).
   Usar el id de una incidencia creada por la API existente. P5 no crea otro login.
5. Introducir id/token: solo memoria, sin URL ni almacenamiento; recargar o cambiar
   consulta descarta el token. El contenedor final recibirá estos datos de la sesión.
6. Consultar y revisar calidad/fuentes. Si falta el contexto, actualizar; un 404
   de contexto no certifica que exista la incidencia.
7. Elegir explícitamente un candidato: backend confirma y persiste. Un cambio
   genera auditoría común; repetir la selección no. Tras conflicto se vuelve a
   consultar sin reenviar automáticamente la elección.

La preview /urban-context.html es sintética y no guarda en backend.
build:urban-context genera ambas entradas en dist/urban-context. /api se reenvía
al puerto 8080 en desarrollo; producción deberá servir API bajo el mismo origen.
No se modifica App.tsx ni la navegación/sesión ajenas.

## Contrato y verificación

La única instantánea HTTP es docs/api/openapi.json, generada por el test general
OpenApiContractTest. Regenerar según docs/api/README.md; nunca editarla a mano.
npm run generate:urban-context usa ese contrato, proyecta temporalmente rutas y
referencias P5 y ejecuta openapi-typescript 7.13.0 aislado; no guarda otro contrato
ni duplica los tipos ajenos. TypeScript 6 permanece intacto.

Tests: servicio de operador con permiso antes del acceso, errores HTTP, login/JWT
reales y auditoría por API pública; Vitest/MSW para estados y selecciones, mapa y
token; suite backend completa, lint y builds. La corrección de concurrencia real
se incorporará y verificará al llegar #85.

## Datos y cierre pendientes

Las capturas de esta preparación están en screenshots/connected-desktop.png y
connected-mobile.png: Chromium real, backend y JWT actuales, con un activo
sintético y teselas abortadas para probar la alternativa de lista/coordenadas.
No prueban una importación municipal ni un mapa base descargado.
La importación sigue desactivada hasta validar los campos oficiales.

Hace falta acceso a datosabiertos.malaga.eu y a a.tile.openstreetmap.org,
b.tile.openstreetmap.org y c.tile.openstreetmap.org. Seguir fuentes-municipales.md,
contrastar ubicaciones reales y no cargar fixtures en una base de producto.
No se amplía el alcance a RF08, RF25, geocodificación o meteorología.
