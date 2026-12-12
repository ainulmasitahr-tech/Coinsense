param(
    [ValidateSet('Run', 'Test')]
    [string]$Action = 'Run'
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'windows-tools.ps1')
$null = Select-CoinSenseJdk
$maven = Find-CoinSenseMaven
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if ($Action -eq 'Run') { & $maven clean javafx:run }
    else { & $maven test }
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
