# Verificación con frontend y backend reales · 2026-12-03

Refs #205, PR #275. Comprobación funcional de `6e0e13e`, con RF08 ya integrado en `develop 01e0032`. No es una medición de capacidad ni sustituye la revisión humana.

## Entorno y alcance

- PostgreSQL 16 nuevo y aislado, sin reutilizar volúmenes o datos del equipo; esquema y usuarios creados por Flyway y el perfil `dev` del repositorio.
- Backend real con Java 17/Spring Boot, JWT y almacenamiento temporal de adjuntos. Importaciones municipales y cierre automático desactivados mediante configuración existente, sin modificar archivos del proyecto.
- Cliente Vite y navegador Chromium instalado en el entorno. Login mediante el formulario y API real: ninguna ruta `/api` simulada. La resolución se comprobó también con `npm run build` y el cliente de producción servido mediante el preview existente.
- Categoría, departamento, incidencias, motivos, comentario y PNG expresamente sintéticos. Coordenadas de Málaga: `36.7213, -4.4214`. Ninguna escritura en bases existentes, restauración del dataset de José ni instalación de dependencias.

## Resultados

| Comprobación | Evidencia y resultado |
|---|---|
| Sesión, roles y presentación | 16 combinaciones: CITIZEN/OPERATOR/TECHNICIAN/ADMIN × 360/1280 px × claro/oscuro. Login real, sin errores JavaScript ni desbordamiento horizontal |
| Sin asignación ni prioridad | Incidencia nueva: «Sin departamento asignado» y «Sin cambios de prioridad» para el personal |
| Departamento histórico inactivo | Asignación real existente; tras desactivar primero su categoría y después el departamento, la ficha recupera el nombre por ID. El backend impide desactivar un departamento mientras tenga categorías activas; no se eludió esa validación |
| Historial con dos páginas | Ocho cambios reales, seis en la primera página y dos al cargar más; sin repetir filas, anterior nula explícita y desaparición del botón al terminar |
| Ciudadano | Ve su detalle y no lanza consultas a asignaciones/prioridad. La API directa del historial de prioridad responde 403 |
| Refresco | Nueva prioridad desde operador; «Actualizar incidencia» recupera el cambio sin simular la API |
| Comentario y foto | Enviados desde la UI, persistidos una sola vez; PNG recuperado con autenticación e idéntico byte a byte. Ambas operaciones conservan `IN_PROGRESS` |
| Autorización de resolución | Un segundo técnico recibe 403 al intentar resolver el trabajo iniciado por el primero |
| Resolución y montaje de P3 | En el build de producción, el técnico que inició el trabajo usa «Resolver» y confirma la nota: backend en `RESOLVED`, nota visible en historial y confirmación de éxito conservada |
| Consultas tras resolver | En producción, dos peticiones a asignaciones y dos a prioridad en todo el recorrido: una inicial y otra tras confirmar el detalle actualizado |
| Detalle inexistente | 404 real: no se consultan asignaciones ni prioridad |
| RF08 integrado | La API del mapa devuelve el punto de Málaga para OPERATOR, con `truncated=false` en este conjunto pequeño; TECHNICIAN mantiene 403, según D-S2. No es una prueba de capacidad ni del ámbito técnico futuro |

Todos los casos anteriores pasaron. En desarrollo, React StrictMode remonta efectos y el contador bruto de asignaciones incluía peticiones canceladas; la aserción de dos consultas se mantuvo y se verificó en el build de producción. No se modificaron componentes ni pruebas para ocultar ese comportamiento de desarrollo.

## Repetición manual

1. Preparar una base PostgreSQL 16 vacía y almacenamiento temporal; arrancar con perfil `dev` según [development.md](../../../development.md). Usar configuración de conexión y puertos propios para no compartir datos existentes.
2. Con ADMIN, crear departamento/categoría sintéticos. Con CITIZEN, crear una incidencia sin asignación y otra de trabajo en las coordenadas indicadas.
3. Con OPERATOR, validar/asignar la segunda y alternar LOW/HIGH ocho veces con motivos distintos. Con TECHNICIAN, empezar el trabajo. Para el caso histórico, desactivar categoría y después departamento usando ADMIN.
4. Abrir el detalle con cada rol, ancho y tema. Comprobar vacíos, nombre inactivo y paginación 6+2. Usar las peticiones del navegador para confirmar que el ciudadano no consulta los bloques protegidos.
5. Cambiar la prioridad con OPERATOR y actualizar la ficha. Guardar un comentario y PNG con TECHNICIAN, comprobar su persistencia y que continúa en curso. Descargar el adjunto con sesión y compararlo con el original.
6. Verificar el 403 de otro técnico al resolver. En el cliente de producción, resolver con el técnico propietario; comprobar nota, estado y recarga de los dos bloques. Comprobar también un ID inexistente y el mapa por API.
7. Retirar únicamente los recursos temporales creados para la comprobación.

## Capturas

Datos sintéticos y API real; tomadas antes de añadir la evidencia y resolver el trabajo.

- [Técnico, 360 px, claro](screenshots/real-mobile-light.png)
- [Administrador, 1280 px, oscuro](screenshots/real-desktop-dark.png)

## Límites

Las tres fuentes municipales y una tesela de Málaga siguen devolviendo `Tunnel connection failed: 403 Forbidden` desde el proxy. Las teselas se bloquearon expresamente durante la navegación para aislar esta comprobación: la ficha muestra el estado degradado y las coordenadas. **La verificación municipal real y la disponibilidad real de OpenStreetMap siguen pendientes.**

Esta prueba no valida AEMET, permisos futuros de #192, el servicio extraído de #243 ni la ficha nueva de intervención #231. No atribuye una relación transaccional entre comentario y adjunto; son operaciones existentes independientes.
