### Fixed

- `postgres-exporter` lee la base que se mide (#439): `run.sh` lo apunta a `urbanpulse_bench` con `POSTGRES_EXPORTER_DB_NAME` antes de la primera repetición, así que el panel de base de datos ya enseña las tablas medidas. Antes leía la de desarrollo y las estadísticas por tabla salían vacías. Para medir con la `v0.2.1`, el comando está en `scripts/performance/README.md`.
