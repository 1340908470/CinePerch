param([switch]$Install)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $env:GRADLE_USER_HOME = "$PSScriptRoot\.local\gradle"
    $env:PICO_HOME = "$PSScriptRoot\.local\pico-sdk"
    $env:ANDROID_HOME = "$PSScriptRoot\.local\android"
    $env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
    $env:Path = "$env:ANDROID_HOME\platform-tools;$env:Path"
    $env:TEMP = "$PSScriptRoot\.local\temp"
    $env:TMP = $env:TEMP
    if ($env:CINEPERCH_JDK) { $env:JAVA_HOME = $env:CINEPERCH_JDK }
    elseif ($env:BICOBICO_JDK) { $env:JAVA_HOME = $env:BICOBICO_JDK }
    $emulatorBuild = if ($Install) { 'true' } else { 'false' }
    .\gradlew.bat assembleDebug testDebugUnitTest "-PpicoEmulator=$emulatorBuild" --console=plain
    if ($LASTEXITCODE) { throw 'Build or tests failed' }
    if ($Install) {
        $serial = 'emulator-5554'
        $status = pico-cli emulator status --adb-device $serial --format json | ConvertFrom-Json
        if (!$status.data.adbOnline -or $status.data.state.avd -ne 'PicoBili_63') {
            throw 'PicoBili_63 is not online on emulator-5554'
        }
        pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device $serial --replace
        if ($LASTEXITCODE) { throw 'Installation failed' }
        pico-cli app launch app.cineperch.player --device $serial
        if ($LASTEXITCODE) { throw 'Launch failed' }
    }
} finally {
    Pop-Location
}
