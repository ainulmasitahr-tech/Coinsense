$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$application = Join-Path $project 'dist/CoinSense Guardian/CoinSense Guardian.exe'
if (-not (Test-Path -LiteralPath $application -PathType Leaf)) {
    throw 'Build the standalone application first by running build-app.bat.'
}
$desktop = [Environment]::GetFolderPath([Environment+SpecialFolder]::DesktopDirectory)
if (-not (Test-Path -LiteralPath $desktop -PathType Container)) { throw 'The Windows Desktop folder is unavailable.' }
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut((Join-Path $desktop 'CoinSense Guardian.lnk'))
$shortcut.TargetPath = $application
$shortcut.WorkingDirectory = Split-Path -Parent $application
$shortcut.IconLocation = "$application,0"
$shortcut.Save()
Write-Output (Join-Path $desktop 'CoinSense Guardian.lnk')
