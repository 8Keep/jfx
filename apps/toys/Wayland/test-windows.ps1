# Use only with your own Windows OpenJFX SDK and trusted Mesa-enabled Java runtime.
# Keep the interactive desktop unlocked and the test windows visible for Robot.
param(
    [Parameter(Mandatory = $true)] [string] $Sdk,
    [Parameter(Mandatory = $true)] [string] $JavaHome
)
$ErrorActionPreference = 'Stop'
$Sdk = (Resolve-Path -LiteralPath $Sdk).ProviderPath
$JavaHome = (Resolve-Path -LiteralPath $JavaHome).ProviderPath
$Java = Join-Path $JavaHome 'bin/java.exe'
$Lib = Join-Path $Sdk 'lib'
$Bin = Join-Path $Sdk 'bin'
foreach ($file in @($Java, (Join-Path $Lib 'javafx.base.jar'), (Join-Path $Lib 'javafx.graphics.jar'),
                    (Join-Path $Lib 'javafx.controls.jar'), (Join-Path $Bin 'prism_es2.dll'))) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing $file" }
}

# Set driver overrides only on the child. Read both streams asynchronously so
# verbose output cannot block the JVM, including on Windows PowerShell 5.1.
$run = [System.Diagnostics.ProcessStartInfo]::new()
$run.FileName = $Java
$run.UseShellExecute = $false
$run.EnvironmentVariables['GALLIUM_DRIVER'] = 'zink'
$run.EnvironmentVariables['MESA_LOADER_DRIVER_OVERRIDE'] = 'zink'
$run.RedirectStandardOutput = $true
$run.RedirectStandardError = $true
$run.Arguments = @(
    "--module-path `"$Lib`" --add-modules javafx.controls --enable-native-access=javafx.graphics"
    "`"-Djava.library.path=$Bin`" -Dprism.order=es2 -Dprism.es2.requireZink=true -Dprism.verbose=true"
    "`"$PSScriptRoot\WaylandSmoke.java`" --stress --check-size --screen-pixels"
) -join ' '
$process = [System.Diagnostics.Process]::Start($run)
try {
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    if (!$process.WaitForExit(150000)) {
        $process.Kill()
        throw 'The Windows Zink screen test timed out'
    }
    $log = $stdout.Result + "`n" + $stderr.Result
    Write-Output $log
    if ($process.ExitCode -ne 0) { throw "Zink smoke test exited with $($process.ExitCode)" }
    # Older SDKs can ignore requireZink, and Quantum can log render failures
    # without failing the Java process. Verify the driver and execution.
    if ($log -notmatch '(?m)^\s*Renderer:\s+zink\b') { throw 'Prism did not report Mesa Zink' }
    if ($log -match '(?m)^\s*(?:[\w.$]*(?:Exception|Error)\b|MESA: error:|Prism: cannot set)') {
        throw 'Renderer failure in Zink smoke test log'
    }
    if ($log -notmatch '(?m)^PASSED\r?$') { throw 'The Zink screen test did not complete' }
} finally {
    $process.Dispose()
}
