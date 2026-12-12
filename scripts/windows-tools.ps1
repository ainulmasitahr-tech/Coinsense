function Find-CoinSenseMaven {
    $maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
    if ($maven) { return $maven }
    $folder = Join-Path $env:USERPROFILE '.maven'
    $install = Get-ChildItem -LiteralPath $folder -Directory -Filter 'maven-*' -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending |
        Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'bin/mvn.cmd') } |
        Select-Object -First 1
    if ($install) { return (Join-Path $install.FullName 'bin/mvn.cmd') }
    throw 'Apache Maven was not found. Install it and add its bin folder to PATH.'
}

function Select-CoinSenseJdk {
    $candidates = @($env:JAVA_HOME)
    $onPath = Get-Command jpackage.exe -ErrorAction SilentlyContinue
    if ($onPath) { $candidates += Split-Path (Split-Path $onPath.Source) }
    $javaFolder = Join-Path $env:ProgramFiles 'Java'
    $candidates += @(Get-ChildItem -LiteralPath $javaFolder -Directory -Filter 'jdk-21*' -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | ForEach-Object FullName)
    foreach ($candidate in $candidates) {
        if (-not $candidate) { continue }
        $packager = Join-Path $candidate 'bin/jpackage.exe'
        if (-not (Test-Path -LiteralPath $packager -PathType Leaf)) { continue }
        if ((& $packager --version) -match '^21(?:\.|$)') {
            $env:JAVA_HOME = $candidate
            return $packager
        }
    }
    throw 'A full Windows JDK 21 is required. Set JAVA_HOME to the folder containing bin/jpackage.exe.'
}
