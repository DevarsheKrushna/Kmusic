$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$jar = Join-Path $PSScriptRoot 'gradle\wrapper\gradle-wrapper.jar'
if ((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne '81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f') {
    throw 'Gradle wrapper verification failed.'
}
$jbr = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
if (!$env:JAVA_HOME -and (Test-Path "$jbr\bin\javac.exe")) { $env:JAVA_HOME = $jbr }
if (!$env:JAVA_HOME -and !(Get-Command javac -ErrorAction SilentlyContinue)) {
    throw 'Install JDK 17 or Android Studio and set JAVA_HOME. See README.md.'
}
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (!(Test-Path "$env:ANDROID_HOME\platforms\android-36\android.jar") -and !(Test-Path 'local.properties')) {
    throw 'Install Android platform 36 and set ANDROID_HOME. See README.md.'
}
& .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --stacktrace
if ($LASTEXITCODE -ne 0) { throw 'Gradle reported a failure. Inspect the first failing task above.' }
Get-Item -LiteralPath '.\app\build\outputs\apk\debug\app-debug.apk' | Select-Object FullName, Length
