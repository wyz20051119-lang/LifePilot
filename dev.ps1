param([ValidateSet('start','test','stop','build','device')][string]$Action = 'start')
$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
Set-Location -LiteralPath $projectRoot

# PostgreSQL's Windows tools fail under this Chinese path; keep the mapping stable across restarts.
if (Test-Path -LiteralPath 'L:\') {
    if (-not ('LifePilot.Native' -as [type])) {
        Add-Type -Namespace LifePilot -Name Native -MemberDefinition '[System.Runtime.InteropServices.DllImport("kernel32.dll", CharSet=System.Runtime.InteropServices.CharSet.Unicode)] public static extern uint QueryDosDevice(string name, System.Text.StringBuilder target, int size);'
    }
    $mapping = [System.Text.StringBuilder]::new(32768)
    [void][LifePilot.Native]::QueryDosDevice('L:', $mapping, $mapping.Capacity)
    if (-not $mapping.ToString().Equals("\??\$projectRoot", [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'L: is already used by another location. See README before changing the runtime drive.'
    }
} else {
    & subst.exe L: $projectRoot
    if ($LASTEXITCODE -ne 0) { throw 'Cannot map L: to project directory' }
}
$pg = 'L:\.tools\postgres\pgsql\bin\pg_ctl.exe'
$python = Join-Path $projectRoot '.venv\Scripts\python.exe'

switch ($Action) {
    'stop' {
        & $pg -D 'L:\.tools\pgdata' -m fast -w stop
        exit $LASTEXITCODE
    }
    'build' {
        if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) { throw 'Set JAVA_HOME to an installed JDK 17 or 21' }
        $env:GRADLE_USER_HOME = 'L:\.tools\gradle-home'
        $gradle = if (Test-Path '.tools\gradle\gradle-8.11.1\bin\gradle.bat') { 'L:\.tools\gradle\gradle-8.11.1\bin\gradle.bat' } else { 'L:\android\gradlew.bat' }
        & $gradle -p 'L:\android' assembleDebug assembleDebugAndroidTest --console=plain
        exit $LASTEXITCODE
    }
    'device' {
        $adb = 'L:\.tools\android-sdk\platform-tools\adb.exe'
        & $adb reverse tcp:8000 tcp:8000
        if ($LASTEXITCODE -ne 0) { throw 'Connect one Android device with USB debugging, then retry' }
        & $adb install -r 'android\app\build\outputs\apk\debug\app-debug.apk'
        if ($LASTEXITCODE -ne 0) { throw 'APK install failed' }
        & $adb shell am start -n cn.shixu.lifepilot/.MainActivity
        exit $LASTEXITCODE
    }
}
& $pg -D 'L:\.tools\pgdata' status *> $null
if ($LASTEXITCODE -ne 0) {
    & $pg -D 'L:\.tools\pgdata' -l 'L:\.tools\postgres.log' -o '-h 127.0.0.1 -p 55432' -w start
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL startup failed; inspect .tools/postgres.log' }
}
if ($Action -eq 'test') { & $python backend/manage.py test }
else { & $python backend/manage.py }
exit $LASTEXITCODE
