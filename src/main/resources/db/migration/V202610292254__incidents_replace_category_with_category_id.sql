-- Categoria de la incidencia desde el catalogo de P1 (P2, spec incidents/009, RF03).
-- category_id sin clave ajena: categories es de identity (ADR-0003). Los textos antiguos no se traducen:
-- solo hay datos de prueba, y traducirlos exigiria leer la tabla de identity (decision 2).

alter table incidents add column category_id bigint;
alter table incidents drop column category;
