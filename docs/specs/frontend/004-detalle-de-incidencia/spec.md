---
estado: implementada
modulo: frontend
rf: [RF05, RF06, RF13, RF24]
autor: juanjosolerg
fecha: 2026-10-31
---
# 004 · Detalle de incidencia con contexto urbano

Issue #137. [CONFIRMADO] Reparto frontend del equipo: P5 construye el detalle
(datos, historial, comentarios y fotos) e integra su contexto. Se aplica la
delegación del usuario para decisiones rutinarias y revisión al final.

## Alcance y propiedad

Pantalla /incidents/:id en features/incidents/detail, sustituyendo únicamente
su hueco asignado en app/routes.tsx. Reutiliza Page, useSession, apiFetch/fetchBlob,
tipos generales generados, UI y tokens --up-* de P1. No cambia backend ni base
P1, formularios/listados P2, acciones/notificaciones P3 o bandeja/mapa general P4.
La adaptación de los componentes urbancontext es propia de P5.

## Contrato confirmado

- GET /api/v1/incidents/{id}: IncidentResponse. El dueño ciudadano y el personal
  pueden leer; un ciudadano ajeno recibe el mismo 404 que una incidencia inexistente.
- GET /api/v1/categories: CategoryResponse[]; id se traduce a nombre sin inventarlo
  si la categoría histórica ya no se devuelve. Fallo de catálogo no oculta el detalle.
- GET /api/v1/incidents/{id}/status-changes, /comments y /attachments: CursorPage
  tipada, orden de API descendente, pageSize/pageToken/nextPageToken.
- POST /comments: body no vacío, máximo 2000; POST /attachments: FormData file,
  JPEG/PNG/MP4, máximo 20 MiB. Contribuyen dueño, OPERATOR y TECHNICIAN;
  El dueño aporta con cualquier rol; ADMIN ajeno solo lee. CLOSED y REJECTED no
  aceptan contribuciones, ni siquiera del dueño; RESOLVED sí.
- GET /api/v1/attachments/{id}/content: fetchBlob con autenticación, nunca token
  en URL; object URL revocada al desmontar/cambiar adjunto o sesión.
- Contexto GET/POST de P5 solo para OPERATOR, con cliente común; 404
  URBAN_CONTEXT_NOT_FOUND se presenta como calculando, no incidencia inexistente.

## Criterios Dado / Cuando / Entonces

1. Dada una sesión autorizada y un id positivo, al abrir el detalle se muestran
   título, descripción, estado, prioridad (o sin prioridad asignada), categoría,
   fechas y coordenadas. Ante
   loading/error/404/403 hay mensajes por code y reintento; cambiar id/sesión no
   muestra respuestas antiguas. No se consultan secciones si falla el detalle.
2. Dado un historial, al cargar más se conserva el orden y cursor de la API;
   actorLabel distingue Tú/Personal/Sistema; el detalle identifica además a la
   Persona que reportó mediante reporterId, sin deducir su rol. Los motivos son
   texto y la creación se añade desde createdAt/reporterId al final de las páginas.
   REPORTED→REPORTED es información solicitada; ASSIGNED→ASSIGNED es reasignación.
3. Dados comentarios, al paginar o enviar uno válido se actualiza la lista. Vacío,
   validación 422 por campo, cierre concurrente 409 y errores desconocidos tienen
   mensajes seguros; se evita doble envío. Sin permiso no hay formulario.
4. Dados adjuntos, se muestran fotos/vídeos autenticados y su paginación, con
   loading/error/reintento independiente. Al añadir evidencia se valida tipo/tamaño
   antes de subir y se recarga la lista; al salir se cancelan descargas y revocan URLs.
5. Dado un operador, se integra el contexto urbano en el detalle: consulta y
   selección explícita, calidad, Málaga y fallback sin teselas. Otros roles ven
   la ubicación de la incidencia sin llamar al contexto protegido. La geometría
   permanece en backend y no se inventan datos ni direcciones.
6. Dadas las maquetas 06/07, la pantalla funciona a 360px con tokens/UI comunes,
   controles de 48px, etiquetas y anuncios accesibles, estados con texto y sin
   desbordamiento. Se mantienen entradas aisladas P5 y sus pruebas.

## Integración con P3

[CONFIRMADO] #131 está integrada en develop 586f8eb. IncidentActions, propio de P5,
monta StaffActionPanel para OPERATOR/TECHNICIAN y ReopenAction para el ciudadano
dueño en RESOLVED. Sus acciones, permisos y peticiones siguen en P3; no se copian
ni modifican. onChanged recarga incidencia e historial. Tras una reapertura propia,
ReopenAction permanece montado con su confirmación hasta salir del detalle.
La recarga mantiene montados el contenido y renderActions; solo historial,
comentarios y adjuntos cambian de key. Un fallo temporal conserva el último
detalle; una denegación 401/403/404 lo retira. Cambiar id/usuario remonta el detalle.

## Ajuste de presentación del criterio 6 · issue #160

El usuario autoriza mejoras visuales conforme a las maquetas y tokens existentes, con decisiones rutinarias delegadas y sin nuevas funciones. El historial se presenta como línea temporal con puntos y conectores, conservando una lista ordenada accesible, la misma secuencia y todos los motivos/actores. Las evidencias conservan fotos y vídeos autenticados, con marco/foco y espaciado coherentes. Los comentarios mantienen los mismos textos y autores con mejor separación visual. Estos cambios no modifican permisos, cursores, formularios ni lógica de contexto. Son independientes de la estructura común de frontend/007 (#159) y afectan solo a P5.

Verificación: tests existentes de orden/cursor/actores, comprobación de lista accesible y aceptación visual a 360/390/1024/1440px con API real. No se representan territorios, usuarios ni funcionalidades que la API no entregue.

## Límites

Sin nuevos endpoints, geocodificación ni identidad paralela. Las verificaciones
municipales y de teselas reales siguen aplazadas. Project requiere herramienta
de gestión no disponible en el conector; Issue etiquetada/asignada/milestone v1.
