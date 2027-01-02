# Validaciones visuales P5 sin depender de AEMET

Refs #243 y #441/#450. Recorrido de la spec015 aprobada, sobre la aplicación de
validación **960f96cc2a275d55594d46bbb4273867a56d8da9**. No requiere actualizar
herramientas, construir imágenes, detener servicios ni repetir Exp2. No es una
validación ejecutada: completar la tabla final con lo observado por la persona.

## 1. Preparación y evidencias

1. Abrir **http://localhost:18173**. Mantener el proyecto `urbanpulse-p5-final`
   que ya está arrancado. No usar los puertos/volúmenes del experimento.
2. Crear una carpeta nueva en Git Bash, sin `set -euo pipefail`:

   ```bash
   VISUAL_DIR="/e/UrbanPulse-p5-validacion-auto/visual-$(date -u +%Y%m%dT%H%M%SZ)"
   mkdir -p "$VISUAL_DIR" && printf '%s\n' "$VISUAL_DIR"
   ```

   Guardar allí notas/capturas nuevas. No reemplazar report.json, checkpoint,
   archivos tar.gz ni informes anteriores. Anotar UTC y SHA960f96cc.
3. Conservar las incidencias1–4 y la selección Puerto de la4: ya están acreditadas.
   Para este recorrido crear **dos reportes funcionales nuevos**, A y B. Utilizar
   datos de prueba, sin nombres/fotos personales ni avisos reales al Ayuntamiento.
4. Preparar dos imágenes propias distinguibles (por ejemplo, PNG con las letras
   A y B creados en Paint). No descargar imágenes ajenas para la prueba.
5. Iniciar sesión como operador de desarrollo para las comprobaciones del personal.
   Las cuentas locales están en docs/development.md; no fotografiar contraseñas,
   tokens, formularios de login, cabeceras ni la configuración privada.

Las capturas acreditan lo visible; los JSON privados y las descargas sirven para
comparar contenido. No enviar un HAR, localStorage ni el contenido de `.env`.

## 2. Dos reportes y su situación anterior

1. Registrar dos ciudadanos de prueba distintos desde `/register` (dominio
   reservado `example.test`, contraseñas privadas). Cerrar sesión entre usuarios.
   No usar un solo ciudadano para acreditar reportes de dos personas.
2. Como ciudadano A, crear un reporte con una categoría activa, título y descripción
   de prueba, adjuntar imagen A y añadir comentario A. Conservar su URL/id.
3. Como ciudadano B, crear otro reporte con la misma categoría y texto muy parecido,
   en el mismo lugar o muy próximo; adjuntar imagen B y comentario B. Conservar id.
   Para el mapa se puede usar el punto público real de Puerto
   **36.716484, -4.4204826**. No es una dirección postal normalizada ni una nueva
   fuente municipal. Si hay otros candidatos cercanos, identificar siempre A/B.
4. Dejar ambos reportes **reportados y sin asignar**; no cerrar/rechazar ni cambiar
   asignaciones para esta prueba. Anotar por separado id de reporte e id operativo.
5. Como operador, abrir ambos detalles. Registrar coordenadas, fecha del reporte,
   contexto territorial, versiones/procedencia y selección de activo si existe.
   Esperar la entrega normal del contexto; no forzar refrescos municipales/AEMET.
   Si falta una de las fotos de contexto, este caso histórico queda pendiente.
6. Abrir cada foto adjunta desde «Fotos y vídeos» y descargar la copia servida por
   el backend. Guardar identificador del adjunto y huella de esa copia, por ejemplo:

   ```bash
   sha256sum "$VISUAL_DIR/foto-A-antes.png" "$VISUAL_DIR/foto-B-antes.png"
   ```

   Usar los nombres/extensiones reales descargados. La copia puede estar procesada
   y sin EXIF: **no** exigir que su hash coincida con el fichero original subido.

## 3. Historial y comentarios

1. En el detalle del operador comprobar datos, mapa/punto, fechas y comentarios.
   «Historial» debe mostrar la creación y los cambios de estado que existan, con
   actor/fecha/motivo cuando corresponda. La ausencia de transiciones nuevas no
   es un fallo: no cambiar estados solo para fabricar un historial.
2. Si se necesita una entrada adicional sin impedir la unión, cambiar una vez la
   prioridad de A con un motivo de prueba y revisar «Historial de prioridad».
   Se trata de un historial separado del de estados.
3. Verificar que cada ciudadano puede abrir su propio reporte y conserva su texto,
   punto, comentario y adjunto. No ampliar permisos para inspeccionar el contexto:
   las comprobaciones P5 se hacen como personal autorizado.
4. Conservar capturas legibles del antes. No esperar un registro de unión en el
   historial de estados: la auditoría general es otro contrato. #443 amplía su
   consulta por incidencias relacionadas y sigue siendo una entrega de José.

## 4. Unión con el contrato disponible

En960f96cc no está la pantalla de unión desde la bandeja de #451. No actualizar
el stack para obtenerla mientras se espera su integración. El endpoint de unión
ya existe: se puede validar su resultado visual mediante Swagger.

1. Abrir **http://localhost:18080/swagger-ui/index.html**. Usar
   `POST /api/v1/auth/login` con la cuenta local del operador y «Authorize» con
   el token obtenido, solo en este navegador. No guardar/compartir su respuesta.
2. Ejecutar `GET /api/v1/search/duplicate-candidates/{incidentId}` con el id
   operativo de A; revisar las páginas si hay más candidatos. Elegir únicamente
   el candidato que relaciona A y B. **Su id es un UUID de candidato**, no A/B.
   Si no aparece, comprobar ambos reportes/estado/punto y esperar el consumidor;
   no fabricar un candidato mediante SQL ni unir otros datos para continuar.
3. Generar una clave nueva para esta operación en otra terminal:

   ```bash
   node -p "require('node:crypto').randomUUID()"
   ```

4. Ejecutar `POST /api/v1/search/duplicates/{id}:merge` con ese UUID de candidato,
   cabecera `Idempotency-Key` generada y cuerpo (sustituir123 por A real):

   ```json
   {"survivorIncidentId":123,"reason":"Validación funcional P5: unión A/B"}
   ```

   Conservar la respuesta: superviviente A, absorbida B y número de reportes.
   Ante respuesta incierta, comprobar el estado y reutilizar **la misma** clave;
   no repetir con otra clave a ciegas. No confirmar/rechazar antes el candidato
   si no lo exige su estado actual.
5. Volver al detalle de A en la aplicación y recargar. Deben aparecer dos reportes,
   sus comentarios y ambos adjuntos. Abrir/descargar los adjuntos y comparar con
   las copias anteriores. La foto de contexto operativa de A debe seguir siendo
   la original de A: no sustituirla por la de B ni recalcularla por la unión.
6. Como cada ciudadano, abrir su URL original: su reporte mantiene origen/contenido
   y referencia la incidencia operativa superviviente. Para el personal, la URL de
   la incidencia operativa absorbida puede dejar de existir; eso no demuestra que
   se hayan perdido el reporte, sus fotografías o su contexto de origen.

Este caso acredita API y resultado en detalle. **No acredita la pantalla #451**.

## 5. Separación y conservación histórica

1. Como operador, desde A abrir «Reportes (2)», elegir **el reporte B** y pulsar
   «Separar reporte». Introducir motivo y confirmar «Separar» una sola vez.
2. Abrir «Abrir la incidencia …» del resultado y anotar el nuevo id operativo C.
   Debe estar reportada y sin asignar. A conserva su reporte; C contiene B.
   La tarjeta de reportes puede ocultarse al quedar uno: comportamiento previsto.
3. Verificar fotos, comentarios, coordenadas y fecha original del reporte B en C;
   A conserva los suyos. Descargar nuevamente las fotos y comparar hashes de las
   copias procesadas. Cada ciudadano debe seguir accediendo a su propio reporte.
4. Comparar el contexto de C con el contexto de B guardado **antes de unir**:
   mismo origen, coordenadas, fechas, versiones, territorio, activos y selección
   original. El `incidentId` de la respuesta es ahora C: esa diferencia es correcta.
   No exigir igualdad byte a byte de todo el DTO sin separar esa identidad.
5. A debe mantener su contexto original. Los campos ausentes, incluida meteorología,
   no se rellenan por unir/separar; D-UC6 conserva la foto aceptada inmutable.

Hay dos conservaciones distintas: **archivos adjuntos del reporte** y **foto de
contexto P5**. Marcar cada una por separado; ver dos miniaturas no demuestra la
conservación de fechas/selección del contexto. No repetir la caída de servicio
de la incidencia4: esa conservación ya tiene evidencia automática real.

## 6. Panel de distritos

1. Abrir **http://localhost:18173/panel** como operador. Anotar período, categoría,
   estados, prioridad, departamento, distrito y fecha de datos. Para comparar A/B
   elegir filtros que los incluyan; no dar por hecho que son las únicas incidencias.
2. Comprobar catálogo y filtrado por un distrito que figure en un contexto real.
   Los once distritos/su copia local ya se acreditaron: no repetir la paginación.
3. Comparar indicadores antes/después de unión y separación. Se cuentan incidencias
   **operativas**, no reportes: dos→una→dos para A/B, si no hay otros cambios y
   todos satisfacen los filtros. Esperar propagación de eventos y caché normal de
   hasta30s; no cambiar TTL, borrar filas ni forzar el refresco para pasar la prueba.
4. El gráfico por distrito cuenta una incidencia una vez **en cada distrito** que
   contiene su punto. Si tiene varios, la suma de las barras puede superar el total
   de incidencias. No confundirlo con doble alta ni exigir un reparto fraccionario.
5. Para0/1/N registrar casos reales identificados: sin distrito, uno y varios.
   «Filtros sin resultados» no acredita una incidencia sin distrito. Si no existe
   un caso real0/N, pedir a Javier su caso/fixture documentado; dejar ese extremo
   visual pendiente. Las pruebas automáticas cubren conjuntos vacíos/múltiples,
   pero no sustituyen una captura del panel desplegado.
6. El mapa del panel **no filtra por distrito ni departamento**, y debe explicar
   esa diferencia; los indicadores sí aplican esos filtros. No declararlo defecto
   de RF08. No se modifica ese contrato en esta validación.

## 7. Móvil, accesibilidad y ausencia de meteorología

1. En herramientas de desarrollo del navegador, activar vista adaptable a375px de
   ancho. Recorrer detalle, fotos, historial, reportes/formulario de separación y
   panel. Indicar «emulación375px», no «probado en teléfono real».
2. Comprobar que no hay desplazamiento horizontal de la página, texto cortado ni
   botones tapados. Los controles del mapa, avisos y fuentes/atribución deben ser
   legibles. Revisar también escritorio y zoom200%, tabulación/foco del formulario.
3. Abrir/cerrar una imagen y volver al detalle; comprobar que no se pierde el
   reporte. Guardar capturas del detalle y del panel a375px con filtros visibles.
4. Con AEMET ausente, el contexto debe explicar ausencia/degradación, no mostrar
   ceros inventados ni bloquear el detalle. Una tarjeta vacía correcta no acredita
   datos meteorológicos poblados. La atribución/fechas/unidades con observación
   real se validarán después de diagnosticar la ingesta.

## 8. Resultado a devolver

Copiar esta tabla a las notas privadas y completar con ids, UTC y capturas.
Enviar notas/capturas saneadas; no toda la carpeta privada del proyecto.

| Caso | Resultado: superado/fallido/pendiente | Evidencia y observación |
|---|---|---|
| A/B: id de reporte e id operativo, categoría, punto, fechas | Pendiente | |
| Historia de estados/prioridad y comentarios | Pendiente | |
| Unión por candidato y dos reportes en A | Pendiente | |
| Fotos adjuntas antes/unión/separación | Pendiente | ids y hashes de copias descargadas |
| Contexto de A conservado; contexto de B conservado al separar a C | Pendiente | comparar excluyendo solo incidentId cambiado |
| Acceso de los dos ciudadanos a su reporte | Pendiente | sin capturas de login/token |
| Panel: caso de un distrito y cambios por unión/separación | Pendiente | filtros y fecha de datos |
| Panel:0/N distritos | Pendiente | caso real o dependencia concreta de Javier |
| Detalle/panel a375px y teclado/zoom | Pendiente | emulación o dispositivo real |
| Ausencia weather explícita | Pendiente | no equivale a AEMET integrado |

Ante un defecto, conservar pantalla, ids de prueba, hora y `requestId` saneado si
existe; detener solo ese caso. No ampliar permisos, editar BD, borrar evidencias
ni repetir automáticamente POST para «arreglarlo».

## Después de la revisión de #455

#455 incorpora diagnóstico Java, no una corrección ya acreditada de la ingesta.
Antes de actualizar nada, comprobar aprobación del **head exacto** y CI verde.
Se facilitará entonces el comando fijado a ese SHA para actualizar exclusivamente
el servicio externo de este stack; no `git pull` general ni el modo completo del
CLI que reconstruye la versión antigua. Conservar aplicación960f96cc, secretos,
BD, pausas/cuota, todos los paquetes e identidades de la imagen realmente ejecutada.

Esperar el ciclo normal, recoger solo phase/reason/status saneados y recuentos de
observaciones. No repetir HEAD, cabeceras, fuentes municipales, selección4 ni la
batería de recuperación. Si aparece meteorología elegible, usar una incidencia
funcional nueva; las fotos antiguas no se rellenan retrospectivamente.
