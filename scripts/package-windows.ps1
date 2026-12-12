param([string]$Maven, [switch]$DesktopTests)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'windows-tools.ps1')
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $packager = Select-CoinSenseJdk
    if (-not $Maven) { $Maven = Find-CoinSenseMaven }
    $job = [Guid]::NewGuid().ToString('N')
    $dist = Join-Path (Get-Location) 'dist'
    $inputFolder = Join-Path (Get-Location) "build/package-$job"
    $stage = Join-Path $dist ".staged-$job"
    $release = Join-Path $dist 'CoinSense Guardian'
    $previous = Join-Path $dist ".previous-$job"
    $running = Get-Process -Name 'CoinSense Guardian' -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -eq (Join-Path $release 'CoinSense Guardian.exe') }
    if ($running) { throw 'Close the packaged CoinSense Guardian window before rebuilding.' }

    $buildArguments = @('-B', '-ntp', 'package', 'dependency:copy-dependencies', '-DincludeScope=runtime', "-DoutputDirectory=$inputFolder")
    if ($DesktopTests) { $buildArguments += '-Dcoinsense.uiTest=true' }
    & $Maven @buildArguments
    if ($LASTEXITCODE -ne 0) { throw 'Maven packaging failed.' }
    Copy-Item -LiteralPath 'build/coinsense-guardian-2.0.0.jar' -Destination $inputFolder
    $arguments = @(
        '--type', 'app-image', '--name', 'CoinSense Guardian', '--app-version', '2.0.0',
        '--input', $inputFolder, '--dest', $stage, '--main-jar', 'coinsense-guardian-2.0.0.jar',
        '--icon', 'src/main/resources/branding/coinsense.ico',
        '--main-class', 'com.mycompany.coinsenseapplication.CoinSenseApplication',
        '--add-modules', 'java.desktop,java.sql,java.logging,java.xml,jdk.unsupported,jdk.crypto.ec'
    )
    & $packager @arguments
    if ($LASTEXITCODE -ne 0) { throw 'jpackage could not build the app image.' }

    $built = Join-Path $stage 'CoinSense Guardian'
    if (-not (Test-Path -LiteralPath (Join-Path $built 'CoinSense Guardian.exe') -PathType Leaf)) {
        throw 'The staged image does not contain a Windows launcher.'
    }
    if (Test-Path -LiteralPath $release) { Move-Item -LiteralPath $release -Destination $previous }
    try { Move-Item -LiteralPath $built -Destination $release }
    catch {
        if (Test-Path -LiteralPath $previous) { Move-Item -LiteralPath $previous -Destination $release }
        throw
    }
    Write-Output (Join-Path $release 'CoinSense Guardian.exe')
}
finally {
    Pop-Location
}
