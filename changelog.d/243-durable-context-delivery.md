### Added

- Contexto remoto durable (urbancontext/014, #243): recibos idempotentes, selección geográfica y AEMET histórica desde copias locales, visualización meteorológica, distritos versionados y conservación de fotos tras unir/separar reportes. La entrega usa el cliente común; los fallos transitorios se recuperan y un DTO inválido no provoca reintentos infinitos.
