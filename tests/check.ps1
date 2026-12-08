$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
Get-ChildItem app/src/main -Recurse -Filter '*.xml' | ForEach-Object {
    [xml](Get-Content -Raw -LiteralPath $_.FullName) | Out-Null
}
if ((Get-FileHash gradle/wrapper/gradle-wrapper.jar).Hash -ne '81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f') {throw 'Wrapper checksum'}
if (Select-String -Path app/src/main/AndroidManifest.xml -Pattern 'INTERNET|MANAGE_EXTERNAL_STORAGE|READ_MEDIA_VIDEO|WRITE_EXTERNAL_STORAGE' -Quiet) {throw 'Unexpected broad permission'}
Write-Output 'PASS: XML parsing, Gradle wrapper checksum, source manifest permission checks'
& g++ -std=c++17 -Wall -Wextra -Werror -O2 tests/audio.cpp -o tests/audio.exe
if ($LASTEXITCODE) {throw 'Native compilation failed'}
& .\tests\audio.exe
if ($LASTEXITCODE) {throw 'Native tests failed'}
