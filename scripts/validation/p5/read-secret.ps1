param([Parameter(Mandatory=$true)][string]$EnvFile)
$ErrorActionPreference = 'Stop'
$secret = Read-Host 'Clave AEMET (oculta; vacia para dejar pendiente)' -AsSecureString
$ptr = [IntPtr]::Zero
try {
  $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
  $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
  if ($plain -match "[`r`n]" -or $plain.Length -gt 4096) { throw 'INVALID_KEY' }
  $text = [IO.File]::ReadAllText($EnvFile)
  $text = [regex]::Replace($text, '(?m)^AEMET_API_KEY=.*\r?$', '')
  # Valor literal entre comillas simples de Compose; no permitir romper la sintaxis.
  if ($plain.Contains("'")) { throw 'INVALID_KEY' }
  $text += "`nAEMET_API_KEY='" + $plain + "'`n"
  [IO.File]::WriteAllText($EnvFile, $text, (New-Object Text.UTF8Encoding($false)))
} finally {
  if ($ptr -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
  $plain = $null
  $secret.Dispose()
}
