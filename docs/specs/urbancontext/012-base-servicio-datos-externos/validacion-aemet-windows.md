# Obtener una muestra AEMET en Windows sin publicar la clave

Refs #243 · validación externa para ADR-0017, todavía proposed. Estos pasos
obtienen evidencia; no aprueban el producto, campos, cuota o contrato del servicio.
No se ha hecho una descarga autenticada desde el entorno de desarrollo.

## 1. Clave y documentación oficiales

1. Abrir la [presentación oficial AEMET OpenData](https://www.aemet.es/es/datos_abiertos/AEMET_OpenData).
2. Seguir desde esa página el alta/obtención de API key, con tu correo. Completar
   la confirmación que pida AEMET; guardar la clave en privado. No pegarla en
   issues, PR, chat, capturas, comandos guardados ni ficheros versionados.
3. Abrir la [documentación interactiva oficial](https://opendata.aemet.es/dist/)
   y revisar condiciones de uso/atribución y cuotas publicadas para tu acceso.
4. Elegir **observación de estación**, no predicción municipal. Consultar el
   inventario oficial y seleccionar una estación de Málaga con coordenadas y
   observaciones disponibles; anotar el identificador real, no asumir uno.
   Conservar inventario/metadatos para comprobar zona, altitud y producto.
5. Copiar de la documentación la URL HTTPS exacta de la operación de observación
   elegida, **sin api_key en query**. No usar una URL supuesta ni un resultado
   de otro producto como si fuese esta observación.

Si la documentación solo ofrece un agregado diario, no asumir que representa
el instante del reporte ni mezclarlo con observación instantánea. Registrar
qué periodo cubre y cuándo estuvo disponible. La elegibilidad se decidirá después.

## 2. Descarga local con PowerShell 5.1

Abrir una terminal PowerShell sin transcript/depuración. Usar una carpeta
**fuera del repositorio**, por ejemplo E:\UrbanPulse-private\aemet. No copiar
variables RS256 ni claves de base de datos. La clave AEMET se introduce oculta y
solo queda en esta sesión; no hay credencial en el texto del comando.

```powershell
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$dir = 'E:\UrbanPulse-private\aemet'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$secret = Read-Host 'Clave AEMET (no se muestra)' -AsSecureString
$env:AEMET_API_KEY = [Net.NetworkCredential]::new('', $secret).Password
try {
    $operation = [Uri](Read-Host 'URL oficial de la operacion, sin api_key ni query')
    if ($operation.Scheme -ne 'https' -or $operation.Host -ne 'opendata.aemet.es' -or
        -not $operation.IsDefaultPort -or $operation.UserInfo -or $operation.Query) {
        throw 'Revisar la URL oficial: HTTPS del proveedor, sin credenciales ni query'
    }
    $reply = Invoke-RestMethod -Method Get -Uri $operation.AbsoluteUri `
        -Headers @{ api_key = $env:AEMET_API_KEY } -MaximumRedirection 0 `
        -TimeoutSec 30 -ErrorAction Stop
    $reply | ConvertTo-Json -Depth 20 | Set-Content -Encoding UTF8 (Join-Path $dir 'respuesta-privada.json')
    foreach ($field in @('datos', 'metadatos')) {
        $url = $reply.$field
        if (-not $url) { continue }
        $resource = [Uri]$url
        if ($resource.Scheme -ne 'https' -or $resource.Host -ne 'opendata.aemet.es' -or
            -not $resource.IsDefaultPort -or $resource.UserInfo) {
            throw 'El destino devuelto requiere revisar su procedencia; no enviar la clave'
        }
        Invoke-WebRequest -UseBasicParsing -Uri $resource.AbsoluteUri `
            -MaximumRedirection 0 -TimeoutSec 30 -ErrorAction Stop `
            -OutFile (Join-Path $dir ($field + '-privado.json')) | Out-Null
    }
    Get-ChildItem $dir -Filter '*-privad*.json' | Get-FileHash -Algorithm SHA256
}
finally {
    Remove-Item Env:AEMET_API_KEY -ErrorAction SilentlyContinue
    Remove-Variable secret -ErrorAction SilentlyContinue
}
```

La segunda descarga no manda la cabecera secreta a las URLs devueltas. Si AEMET
usa otro host/redirección o necesita otra forma de autenticación, parar y revisar
la documentación; no desactivar TLS, ampliar destinos ni reenviar la key a ciegas.
Si la respuesta no aporta datos/metadatos, conservarla privada y comprobar el
estado/mensaje oficial; no interpretar esa ausencia como un dataset vacío válido.
No reintentar en bucle: ante 429 respetar Retry-After/cuota; ante error no inventar
observaciones. Este procedimiento no certifica que exista cobertura histórica.

## 3. Qué conservar y qué compartir

Conservar originales privados sin editar, con fecha UTC de descarga, operación,
producto/estación y hash SHA-256. Leer los metadatos y anotar:

- Identificador, nombre y coordenadas oficiales de estación, cobertura disponible.
- Campos reales, tipos, unidades y reglas de ausencias; fecha/zona horaria e
  intervalo de cada observación, no solo fecha de descarga.
- Condiciones de uso/atribución y cuota publicadas; si no aparecen, pendiente.
- Un caso válido y, si el proveedor lo permite, ausencia de datos/estación y
  respuesta limitada; no provocar un 429 consumiendo cuota intencionadamente.

Para revisión, crear una **copia saneada** de datos y metadatos, sin clave,
Authorization, correo, cookies, datos de tu perfil ni URLs temporales con tokens.
No compartir respuesta-privada.json directamente. Mantener campos/valores del
proveedor intactos; declarar cualquier recorte y relacionarlo con el hash del
original. La URL pública de operación sin secretos y la ficha/condiciones se
pueden citar. Guardar la clave fuera de Git; comprobar la copia antes de adjuntarla.

Juanjo puede adjuntar aquí las copias saneadas y sus metadatos para validar el
parser y concretar la spec. No necesita entregar la clave al asistente ni a una
PR. CI usará fixtures identificadas/saneadas, sin consultar AEMET con secretos.

## Fuentes municipales ya usadas

Para barrios/distritos/paradas no se necesita key AEMET. Se conservan las URLs,
formatos y verificación de [fuentes-municipales.md](../fuentes-municipales.md)
y #170; si se solicita una muestra nueva, descargar del enlace oficial, conservar
ficha/fecha/licencia/hash y no sustituirla por geometrías inventadas. El callejero
RF04 no bloquea esta primera entrega y sigue separado en #335.
