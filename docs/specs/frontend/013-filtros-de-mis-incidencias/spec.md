---
estado: implementada
modulo: frontend
rf: [RF06]
autor: Fernando Pinilla Molina
fecha: 2026-11-30
---

# 013 · Filtros de la bandeja ciudadana

[#193](https://github.com/josejavigb/urbanpulse-/issues/193) · Contrato de [incidents/012](../../incidents/012-filtros-de-reportes-propios/spec.md) · Amplía [frontend/005](../005-mis-incidencias/spec.md).

## Objetivo

Buscar reportes propios desde /incidents y distinguir una cuenta sin incidencias de una búsqueda sin coincidencias.

## Alcance

Conservar el diseño de bandeja, la navegación superior y los dos temas. Integrar los filtros de estado y categoría, el orden y la paginación real en escritorio y móvil. Los recorridos simulados de #208 y la vista de avisos siguen sus propias issues.

## Criterios de aceptación

1. Dada la bandeja inicial, cuando se abre, entonces solicita reporter=me y la primera página con la configuración histórica. Una cuenta vacía conserva la acción de crear incidencia.
2. Dadas dos páginas cargadas, cuando se cambia estado, categoría u orden, entonces se inicia una consulta de servidor sin token anterior. Si la respuesta anterior llega tarde, se mantiene el resultado vigente.
3. Dado un filtro con coincidencias, cuando se solicita otra página, entonces viajan los mismos criterios y el cursor devuelto. Cuando no quedan resultados desaparece la acción de paginar.
4. Dada una consulta sin coincidencias, cuando se muestra el vacío, entonces ofrece limpiar filtros. Dado un error recuperable, el reintento conserva la selección.
5. Dados móvil y escritorio en ambos temas, cuando se cambian los controles con teclado o interacción táctil, entonces los controles tienen etiqueta accesible, el orden activo se reconoce y la pantalla conserva acceso al detalle.

## Contrato (ADR-0008)

Consumir GET /api/v1/incidents con los parámetros de incidents/012 y el catálogo existente de categorías. Mantener el token opaco. Generar los tipos desde la instantánea OpenAPI aprobada. El frontend no envía un ID de propietario.

## Eventos (ADR-0004)

Interacción local de consulta. Sin eventos de dominio.

## Datos (ADR-0005)

Estado de filtros, cursor y petición vigente en el cliente. PostgreSQL permanece bajo la responsabilidad de P2.

## Impacto en otros módulos

El hook de lista también se usa en detalle. Conservar su comportamiento allí y cubrir su regresión si se modifica. Coordinar estilos y controles con [las vistas acordadas](../../../frontend/segunda-iteracion/vistas-aprobadas/README.md).

## Supuestos

- [CONFIRMADO] La pantalla de frontend/005 solicita 20 elementos y ya distingue carga, error y páginas posteriores.
- [CONFIRMADO] El [diseño de «Mis reportes»](https://www.figma.com/design/LOH1csso5JmxePJwuOC2ao?node-id=1-37) muestra «Estado: todos» y «Más recientes». Fernando aprobó añadir un selector de categoría junto al de estado y ofrecer «Más antiguas» en el mismo selector de orden.

## Preguntas abiertas

Ninguna para #193.
