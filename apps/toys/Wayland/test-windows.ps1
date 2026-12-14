# Use only with your own Windows OpenJFX SDK and trusted Mesa-enabled Java runtime.
param(
    [Parameter(Mandatory = $true)] [string] $Sdk,
    [Parameter(Mandatory = $true)] [string] $JavaHome
)
$ErrorActionPreference = 'Stop'
$Java = Join-Path $JavaHome 'bin/java.exe'
$Lib = Join-Path $Sdk 'lib'
$Bin = Join-Path $Sdk 'bin'
foreach ($file in @($Java, (Join-Path $Lib 'javafx.graphics.jar'), (Join-Path $Bin 'prism_es2.dll'))) {
    if (!(Test-Path -LiteralPath $file)) { throw "Missing $file" }
}
$oldDriver = $env:GALLIUM_DRIVER
$oldOverride = $env:MESA_LOADER_DRIVER_OVERRIDE
try {
    $env:GALLIUM_DRIVER = 'zink'
    $env:MESA_LOADER_DRIVER_OVERRIDE = 'zink'
    & $Java --module-path $Lib --add-modules javafx.controls --enable-native-access=javafx.graphics `
        "-Djava.library.path=$Bin" "-Dprism.order=es2" "-Dprism.es2.requireZink=true" `
        "-Dprism.verbose=true" (Join-Path $PSScriptRoot 'WaylandSmoke.java') --stress --check-size
    if ($LASTEXITCODE -ne 0) { throw "Zink smoke test exited with $LASTEXITCODE" }
} finally {
    $env:GALLIUM_DRIVER = $oldDriver
    $env:MESA_LOADER_DRIVER_OVERRIDE = $oldOverride
}
