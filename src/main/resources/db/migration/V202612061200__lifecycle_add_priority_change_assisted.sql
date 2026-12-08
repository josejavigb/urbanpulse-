-- Cambio de prioridad asistido (P3, spec lifecycle/012, RF10): true si el operador acepto la prioridad sugerida para
-- la categoria de la incidencia. Las filas que ya existen fueron manuales y quedan con false. Sin indice: no se
-- filtra ni se ordena por esta columna (decision 11).

alter table priority_changes add column assisted boolean not null default false;
