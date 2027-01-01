# Entradas del changelog

Cada PR no trivial deja aquí su entrada en un fichero propio, en lugar de editar `CHANGELOG.md`. Así dos PR abiertas a la vez no chocan en las mismas líneas.

## Formato

Un fichero por PR, `<issue>-<slug>.md`, con el número del issue y un nombre corto en inglés y kebab-case. Dentro, la categoría y la entrada, en español. Por ejemplo, `123-export-incidents.md`:

```markdown
### Added

- Exportar las incidencias a CSV (spec `search/099`, issue #123): el operador descarga las de la bandeja con los filtros aplicados.
```

Las categorías son las de `CHANGELOG.md`: `Added`, `Changed`, `Deprecated`, `Removed`, `Fixed` y `Security`. Si la PR necesita varias, van en el mismo fichero.

## Al sacar una versión

En la PR que prepara la versión:

1. Copia cada entrada a su categoría en la sección de la versión de `CHANGELOG.md`, junto con lo que quede en `[Unreleased]`.
2. Borra los ficheros que has copiado. Este README se queda.
