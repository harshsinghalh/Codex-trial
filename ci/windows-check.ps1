$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$dest=Join-Path $env:RUNNER_TEMP 'VoxInstalled'
$env:VOX_QA=Join-Path $PWD 'capture'
New-Item -ItemType Directory -Force -Path capture,driver,'driver/META-INF/services'|Out-Null
Copy-Item fixtures/test.pcm capture/
python -m pip install -q numpy scipy imageio-ffmpeg
javac --release 17 -encoding UTF-8 -cp "$dest\app\*" -d driver ci/windows/VirtualMixer.java
'app.voxaegis.VirtualMixer'|Set-Content -Encoding ascii driver/META-INF/services/javax.sound.sampled.spi.MixerProvider
jar --create --file capture/driver.jar -C driver .
# Add only the test audio device to the launcher's classpath on this disposable runner.
$cfg=Join-Path $dest 'app\VoxAegis.cfg'
$old=Get-Content -Raw $cfg
$lines=$old.Replace('[Application]',"[Application]$([Environment]::NewLine)app.classpath=$env:VOX_QA\driver.jar")
Set-Content -Path $cfg -Value $lines -Encoding utf8NoBOM
$server=Start-Process python -ArgumentList 'ci/live_receiver.py capture' -NoNewWindow -PassThru
try {
    for($n=0; $n -lt 100 -and !(Test-Path capture/port); $n++){Start-Sleep -Milliseconds 100}
    $app=Start-Process -FilePath "$dest\VoxAegis.exe" -PassThru
    if (!$app.WaitForExit(210000)) { $app.Kill(); throw 'Installed EXE timed out' }
    if ($app.ExitCode -ne 0) {throw "Application failed: $($app.ExitCode)"}
    if (!$server.WaitForExit(10000) -or $server.ExitCode -ne 0){throw 'Stream failed'}
} finally {
    if (!$server.HasExited) { $server.Kill() }
    if(Test-Path capture/driver.log){ Get-Content capture/driver.log }
    Set-Content -Path $cfg -Value $old -Encoding utf8NoBOM
}
python ci/check_output.py capture
