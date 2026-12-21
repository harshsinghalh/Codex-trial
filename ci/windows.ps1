$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
python ci/deps.py windows
$files = (Get-ChildItem -Recurse -Path shared,windows,tests -Filter '*.java').FullName
New-Item -Type Directory -Path classes,out,build | Out-Null
javac --release 17 -encoding UTF-8 -cp 'input/*' -d classes $files
java -cp 'classes;input/*' app.voxaegis.SelfTest input/model cache/test.wav
if (!$env:RUNNER_TEMP) { $env:RUNNER_TEMP = $env:TEMP }
@'
Manifest-Version: 1.0
Main-Class: app.voxaegis.Studio
Class-Path: vosk.jar jna.jar json.jar

'@ | Set-Content -Encoding ascii build/manifest.txt
jar --create --file input/studio.jar --manifest build/manifest.txt -C classes .
Copy-Item NOTICE.md input
jlink --add-modules java.desktop,java.logging,java.management,jdk.unsupported,java.naming,java.prefs,jdk.charsets --strip-debug --no-header-files --no-man-pages --compress=2 --output runtime
jpackage --type app-image --name VoxAegis --app-version 0.3.1 --dest build --input input --runtime-image runtime --main-jar studio.jar --main-class app.voxaegis.Studio --java-options "-Dfile.encoding=UTF-8"
$compiler = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Inno Setup 6\ISCC.exe'
if (!(Test-Path $compiler)) {
    choco install innosetup --no-progress --yes
}
& $compiler /Qp ci/setup.iss
$dest = Join-Path $env:RUNNER_TEMP 'VoxInstalled'
$installer = Start-Process -FilePath '.\out\VoxAegis.exe' -ArgumentList "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /DIR=""$dest""" -Wait -PassThru
if ($installer.ExitCode -ne 0) { throw 'Installation check failed' }
if (!(Test-Path "$dest\VoxAegis.exe")) { throw 'Packaged executable missing' }
& "$dest\runtime\bin\java.exe" -cp "$dest\app\*" app.voxaegis.SelfTest "$dest\app\model" cache/test.wav
$proc = Start-Process -FilePath "$dest\VoxAegis.exe" -PassThru
Start-Sleep 6
if ($proc.HasExited) { throw "Installed launcher closed during startup. Exit code $($proc.ExitCode)" }
$proc.Kill()
Write-Host 'Windows installed application startup passed'
Get-Item out/VoxAegis.exe | Format-List Name,Length
