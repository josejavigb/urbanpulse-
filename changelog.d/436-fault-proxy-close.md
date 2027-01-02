### Fixed

- `S3AttachmentStorageContractTest` ya no falla a veces en el CI (#436): al dejar de escuchar, el proxy de fallos de los tests espera a que termine el hilo que acepta conexiones, así que ninguna entra después del cierre.
