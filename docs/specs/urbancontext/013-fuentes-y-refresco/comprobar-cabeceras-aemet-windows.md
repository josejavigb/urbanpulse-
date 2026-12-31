# AEMET · Content-Type y codificación reales · Windows PowerShell5.1

Refs #402/#243. Una comprobación manual, **no una carga ni medición oficial**.
No modifica Exp2, su base ni fotografías. Consume hasta3solicitudes de AEMET:
operación6175X, datos y metadatos. No ejecutar a la vez que el refresco activo
con la misma clave; respetar presupuesto/Retry-After. Sin reintentos automáticos.

Abrir PowerShell5.1 en el worktree de etapa4 y pegar el bloque entero. Introducir
la clave en el diálogo protegido; **no** escribirla en la orden ni compartirla.
El script no imprime ni guarda los cuerpos, el sobre, la clave o las URLs
temporales. Solo produce un resumen saneado de cabeceras/validación/hash de
datos/metadatos. No desactiva TLS ni sigue redirecciones. No subir transcripciones.

```powershell
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$handler = [Net.Http.HttpClientHandler]::new()
$handler.AllowAutoRedirect = $false
$client = [Net.Http.HttpClient]::new($handler)
$client.Timeout = [TimeSpan]::FromSeconds(20)
$client.MaxResponseContentBufferSize = 2097152
$key = Read-Host 'Clave AEMET (no se mostrará)' -AsSecureString
$ptr = [IntPtr]::Zero
$rows = [Collections.Generic.List[object]]::new()
function Read-AemetResponse($uri, $phase, $secret, $maximum) {
  $u = [Uri]$uri
  if ($u.Scheme -ne 'https' -or $u.Host -ne 'opendata.aemet.es' -or $u.Port -ne 443 -or $u.UserInfo -or $u.Fragment) {
    throw 'Destino no permitido'
  }
  $request = [Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get, $u)
  $response = $null
  try {
    if ($secret) { [void]$request.Headers.TryAddWithoutValidation('api_key', $secret) }
    $response = $client.SendAsync($request).GetAwaiter().GetResult()
    $status = [int]$response.StatusCode
    $type = $response.Content.Headers.ContentType
    $mime = if ($null -eq $type) { '(ausente)' } else { $type.MediaType }
    $charset = if ($null -eq $type -or -not $type.CharSet) { '(ausente)' } else { $type.CharSet.Trim('"') }
    if ($mime -notmatch '^[a-zA-Z0-9/+._()-]{1,80}$') { $mime = '(no-estandar)' }
    if ($charset -notmatch '^[a-zA-Z0-9._()-]{1,40}$') { $charset = '(no-estandar)' }
    $bytes = $response.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
    if ($bytes.Length -gt $maximum) { throw 'Cuerpo excesivo' }
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $utf8Valid = $true
    try { [void]$utf8.GetString($bytes) } catch { $utf8Valid = $false }
    $decoded = $null
    $decodedText = $null
    $jsonValid = $true
    try {
      $encoding = if ($charset -eq '(ausente)') { $utf8 } else { [Text.Encoding]::GetEncoding($charset) }
      $decodedText = $encoding.GetString($bytes)
      $decoded = $decodedText.TrimStart([char]0xFEFF) | ConvertFrom-Json
    } catch { $jsonValid = $false }
    $hash = $null
    if ($phase -ne 'operacion') {
      $sha = [Security.Cryptography.SHA256]::Create()
      try { $hash = ([BitConverter]::ToString($sha.ComputeHash($bytes))).Replace('-', '').ToLowerInvariant() }
      finally { $sha.Dispose() }
    }
    $rows.Add([pscustomobject]@{
      phase=$phase; status=$status; contentType=$mime; charset=$charset;
      bytes=$bytes.Length; utf8Valid=$utf8Valid; jsonValidDeclared=$jsonValid;
      asciiOnly=(-not ($bytes | Where-Object { $_ -gt 127 } | Select-Object -First 1));
      encodingAgreement=($utf8Valid -and ($utf8.GetString($bytes) -ceq $decodedText)); sha256=$hash
    })
    if ($status -ne 200 -or -not $jsonValid) { throw 'Respuesta no utilizable' }
    return $decoded
  } finally {
    if ($null -ne $response) { $response.Dispose() }
    $request.Dispose()
  }
}
try {
  $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($key)
  $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
  $envelope = Read-AemetResponse 'https://opendata.aemet.es/opendata/api/observacion/convencional/datos/estacion/6175X' 'operacion' $plain 65536
  $plain = $null
  if ($envelope.estado -ne 200 -or -not $envelope.datos -or -not $envelope.metadatos) { throw 'Producto sin datos' }
  $data = Read-AemetResponse $envelope.datos 'datos' $null 2097152
  $metadata = Read-AemetResponse $envelope.metadatos 'metadatos' $null 262144
} catch {
  Write-Warning 'Comprobacion incompleta; no reintentar automaticamente ni compartir excepciones/URLs. El resumen indica hasta donde llego.'
} finally {
  if ($ptr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
  $plain = $null; $envelope = $null; $data = $null; $metadata = $null
  $key.Dispose(); $client.Dispose(); $handler.Dispose()
}
$rows | Format-Table -AutoSize
```

Envíame **solo las filas de ese resumen**, más la fecha/hora y zona horaria.
Con asciiOnly=true los bytes no permiten distinguir codificaciones compatibles
con ASCII: registrar la cabecera, sin afirmar una codificación por esa prueba.
Sin captura de clave, sobre, datos ni URLs. Un estado no200 o tabla incompleta
no valida el contrato. Si el tipo no es JSON o los bytes no son UTF8, no
activaremos ni relajaremos el cliente por suposición: contrastaremos la
codificación observada con el producto/documentación y añadiremos la regresión
correspondiente antes de ajustar el adaptador. Las muestras anteriores no
acreditan cabeceras. No repetir esta consulta para «hacerla pasar».
