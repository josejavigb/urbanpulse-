# Plan · 017 · Recorrido ciudadano con fallos reproducibles

[Spec](spec.md) · #208 · Fernando Pinilla Molina

## Implementación y verificación

1. Arrancar la misma aplicación con una configuración Vite de desarrollo independiente. La compilación de distribución conserva la entrada habitual. Comprobar la entrada y ejecutar `npm run build` desde `frontend`.
2. Interceptar las peticiones del cliente ciudadano solo en esta entrada. Mantener el reporte y sus archivos en la pestaña. Probar filtros, paginación, acceso a archivos y recuperación con `npm run test:citizen-preview`. La suite `npm test` también ejecuta esos casos.
3. Validar en navegador los cuatro escenarios siguientes con teclado a 360 px y en escritorio. Revisar la diferencia entre fallo conocido y escritura incierta antes de conectar el proveedor real.

## Cómo recorrerlo

Desde `frontend`, ejecutar `npm ci` si faltan las dependencias y después `npm run dev:citizen-preview`. Abrir `http://127.0.0.1:5176`. Los controles de escenarios aparecen antes de la navegación. Cambiar de escenario o recargar reinicia los datos sintéticos.

| Escenario | Qué comprobar |
|---|---|
| Bandeja vacía | Aparece «Crear incidencia». Abrirlo lleva al alta. |
| Con reportes | Filtrar por «Cerrada» deja la lista sin coincidencias. «Limpiar filtros» recupera la farola del muelle. |
| Segundo adjunto rechazado | Crear un reporte con título, ubicación y dos PNG o JPEG. El mensaje identifica el archivo fallido. Abrir «Ver la incidencia», comprobar que hay un archivo, seleccionar únicamente el segundo y pulsar «Añadir archivo». Deben verse ambos en el mismo detalle. |
| Error de red | La lista muestra «Reintentar incidencias». Pulsar «Restablecer red» y activar el reintento con Intro. |

## Matriz de sustitución para P1–P5

| Bloque y responsable | Respuesta de la vista previa | Cuándo y cómo contrastarla |
|---|---|---|
| P1 · Nacho | Ciudadana sintética en `users/me` y catálogo de dos categorías. | Identidad y catálogo ya funcionan. Validar con una cuenta ciudadana y categorías reales en el arranque habitual. #235 y #280 corresponden a técnicos. |
| P2 · Fernando | Bandeja, alta y consulta del reporte. Fotos y vídeos en memoria con un rechazo conocido antes de guardar. | Repetir con dos ciudadanos tras #197 para validar el vínculo privado y con almacenamiento externo tras #198–#200 para validar bytes, cuotas, autorización y recuperación ante timeout. |
| P3 · José | Contador de avisos a cero e historial sin transiciones adicionales. | Contrastar el historial y los avisos reales después de una transición. #225 sirve al trabajo del técnico. |
| P4 · Javi | El recorrido no invoca la búsqueda ni el mapa del personal. | #204 conserva sus pruebas de selección y filtros. |
| P5 · Juanjo | El detalle ciudadano usa su componente de ubicación actual. El contexto del operador queda fuera del escenario. | Verificar la integración urbana en #205 con un operador. Para probar el alta con la cartografía sin conexión, usar coordenadas manuales. |

## Orden del trabajo

- **Ahora** · #208 ofrece un recorrido reproducible. #202 y #203 se pueden preparar en paralelo con el diseño aprobado en #201. Para adoptar un motor o proveedor nuevo, seguir el ADR indicado en #201.
- **Adjuntos** · En #198, preparar el contrato detrás de `AttachmentStorage` con un proveedor de pruebas mientras se acuerda el ADR del proveedor. #199 añade cuotas y metadatos. #200 comprueba recuperación. El caso simulado de #208 puede servir de regresión para las pantallas.
- **Reportes normalizados** · La documentación de #190 está integrada. Completar #196 para disponer del identificador estable y avanzar después con #197.
- **Acceso del personal** · Para #192, usar dobles en pruebas de pertenencia (#235, PR #280) y reasignación (#225). La spec incidents/011 vive en #265. Fernando y José deben acordar cómo llega la asignación vigente a P2 con las dependencias permitidas por ADR-0003. El límite de acceso de producción se valida con fuentes reales antes de cerrar D-22.
- **Mediciones** · Preparar datos y consultas para #195 ahora. Reservar las cifras comparables para el kit común #237 y los datos de José. La observabilidad de #246 distingue las series sintéticas de las mediciones de DD-007.
