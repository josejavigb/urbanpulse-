# Probar la preparación del mapa conectado de P5

Esta rama se actualiza contra develop 38b45fc, que ya incorpora #82/#85.
Adapta código propio de #90 a permisos, auditoría y contrato comunes.
La integración de esta entrega se realiza mediante revisión y PR contra develop.

## Arranque

1. Iniciar PostgreSQL y backend con perfil `dev` siguiendo
   [desarrollo local](../../../development.md). Desde #359 (ADR-0024), el monolito
   necesita `JWT_PRIVATE_KEY` (RSA PKCS#8) y `JWT_PUBLIC_KEY` (X.509/SPKI),
   en PEM o Base64 en una línea. Generar el par una sola vez con
   `node scripts/jwt-keys.mjs >> .env`; retirar antes las asignaciones vacías
   de esas variables si se copió `.env.example`. No guardar claves en el repositorio,
   capturas, resultados de carga ni logs. `.env` permanece ignorado por Git.
2. En frontend: npm ci y npm run dev:urban-context.
3. Abrir http://localhost:5173/urban-context-live.html: vista de Málaga
   (36.7213,-4.4214), sin marcadores inventados antes de consultar.
4. Obtener un token de operador mediante el login existente de P1 (Swagger).
   Usar el id de una incidencia creada por la API existente. P5 no crea otro login.
   Tras cambiar a RS256 o rotar el par, volver a iniciar sesión: los tokens anteriores
   dejan de ser válidos. El navegador y el kit usan el token devuelto por login;
   no necesitan leerlo ni conocer la clave privada.
5. Introducir id/token: solo memoria, sin URL ni almacenamiento; recargar o cambiar
   consulta descarta el token. El contenedor final recibirá estos datos de la sesión.
6. Consultar y revisar calidad/fuentes. Si falta el contexto, actualizar; un 404
   de contexto no certifica que exista la incidencia.
7. Elegir explícitamente un candidato: backend confirma y persiste. Un cambio
   genera auditoría común; repetir la selección no. Tras conflicto se vuelve a
   consultar sin reenviar automáticamente la elección.

La consulta ADMIN de auditoría puede filtrar por resourceType=INCIDENT y
resourceId=id de incidencia: la asociación comparte historial con lifecycle.

La preview /urban-context.html es sintética y no guarda en backend.

El futuro servicio de datos externos recibirá **solo `JWT_PUBLIC_KEY`** para
verificar firma/caducidad y exigir sus roles (ADR-0024). No se le entrega la
privada ni se reutiliza el token del usuario como credencial del canal entre
servicios: ese canal sigue ADR-0023. Esta guía no implementa ese servicio.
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
token; suite backend completa, lint y builds. UrbanContextOperatorConcurrencyTest
verifica la corrección real de #85 desde el servicio protegido y la auditoría
única del ganador; el rollback exterior no deja selección ni publicación.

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
