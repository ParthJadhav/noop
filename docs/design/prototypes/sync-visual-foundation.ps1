$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$source = Join-Path $root 'whoop-inspired.css'
if (-not (Test-Path -LiteralPath $source)) { throw "Missing style source: $source" }
$css = [System.IO.File]::ReadAllText($source)
$enc = New-Object System.Text.UTF8Encoding($false)
$pattern = '(?s)<style id="noop-shared-visual-foundation">.*?</style>'
$replacement = "<style id=`"noop-shared-visual-foundation`">`n$css`n</style>"
$updated = 0
Get-ChildItem -LiteralPath $root -Directory | ForEach-Object {
    $file = Join-Path $_.FullName 'index.html'
    if (-not (Test-Path -LiteralPath $file)) { return }
    $html = [System.IO.File]::ReadAllText($file)
    if ($html -notmatch $pattern) { throw "Shared visual foundation not found in $file" }
    $html = [regex]::Replace($html, $pattern, [System.Text.RegularExpressions.MatchEvaluator]{ param($match) $replacement }, 1)
    [System.IO.File]::WriteAllText($file, $html, $enc)
    $updated++
}
Write-Output "Synchronized visual foundation in $updated prototypes."
