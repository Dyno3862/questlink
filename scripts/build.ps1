param([string]$JavaHome=$env:JAVA_HOME, [string]$SdkPath=$env:ANDROID_HOME)
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
Push-Location $repoRoot
try {
    if (-not $JavaHome) {
        $jdk=Get-ChildItem -LiteralPath (Join-Path $repoRoot '.tools/jdk') -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($jdk) { $JavaHome=$jdk.FullName }
    }
    if (-not $SdkPath -and (Test-Path 'C:/Users/jonah/qltools/sdk')) { $SdkPath='C:/Users/jonah/qltools/sdk' }
    if (-not $JavaHome) { throw 'Set JAVA_HOME to a JDK 17 installation.' }
    $env:JAVA_HOME=$JavaHome
    if ($SdkPath) { $env:ANDROID_HOME=$SdkPath }
    & .\gradlew.bat :core:test :phone:assembleDebug :quest:assembleDebug :phone:lintDebug :quest:lintDebug
    if ($LASTEXITCODE -ne 0) { throw 'Build or checks failed.' }
    New-Item -ItemType Directory -Force artifacts | Out-Null
    Copy-Item -LiteralPath 'phone/build/outputs/apk/debug/phone-debug.apk' -Destination 'artifacts/QuestLink-Phone.apk'
    Copy-Item -LiteralPath 'quest/build/outputs/apk/debug/quest-debug.apk' -Destination 'artifacts/QuestLink-Quest.apk'
    Get-FileHash -Algorithm SHA256 artifacts/QuestLink-Phone.apk,artifacts/QuestLink-Quest.apk | Format-Table
} finally { Pop-Location }
