---
name: adr
description: "Crear o sustituir un Architecture Decision Record (ADR) de UrbanPulse en docs/architecture/adrs y mantener coherente el modelo C4 (workspace.dsl). Úsala cuando una decisión sea costosa de cambiar, afecte a varios módulos o a un atributo de calidad, o al introducir una tecnología nueva."
---

# ADR en UrbanPulse

## ¿Merece un ADR?

- **Sí:** elegir o añadir una tecnología (base de datos, caché, broker, librería grande), cambiar las fronteras entre módulos o la forma en que se comunican, la estrategia de seguridad, el despliegue, o cualquier cosa que afecte a un atributo de calidad medible.
- **No:** nombres de clases, detalles internos de un módulo, refactors locales.

Si dudas, pregúntate si cambiarlo dentro de un mes costaría más de un día. Si la respuesta es sí, escribe el ADR.

## Pasos

1. Lee `docs/architecture/adrs/README.md` para ver el índice y el último número.
2. Copia `docs/architecture/adrs/template.md` a `NNNN-verbo-decision.md`: siguiente número, 4 dígitos, minúsculas y guiones.
3. Rellénalo:
   - `status: proposed` y la fecha de hoy en la cabecera YAML.
   - Título en infinitivo.
   - Contexto con los RF y **atributos de calidad medibles** (por ejemplo, "p95 < 500 ms con 50 000 incidencias"), no adjetivos.
   - Al menos 2 opciones reales.
   - Decisión con reglas concretas.
   - Consecuencias con sus (+) y (−), y un criterio para revisar la decisión si aplica.
   - Verificación: qué test o métrica demuestra que se cumple.
4. Si cambia la estructura (contenedores, componentes, sistemas externos o relaciones), actualiza `docs/architecture/workspace.dsl` en el mismo cambio. Los elementos que aún no se implementan llevan el tag `"Futuro"`.
5. Añade una fila al índice del `README.md` de la carpeta.
6. Breve y en español. Un ADR no es un documento de diseño: 1 o 2 pantallas como máximo.

## Sustituir una decisión

**Nunca reescribas un ADR `accepted`.** Crea el nuevo con la decisión revisada y, en el antiguo, cambia solo la cabecera a `status: superseded by NNNN`. En el nuevo, enlaza el antiguo: `Sustituye a [0006](0005-....md)`. Structurizr convierte ese enlace en una relación entre decisiones.

## Comprobación

Con Structurizr local en marcha, recarga la página: la pestaña **Decisions** debe mostrar el ADR nuevo. Si la página falla, el error está en `docs/architecture/.structurizr/logs/structurizr.log`.
