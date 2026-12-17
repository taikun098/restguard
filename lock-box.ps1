$ErrorActionPreference='Stop'
$adb='C:\Users\user\platform-tools\adb.exe'
$d='192.168.0.118:5555'
$log='D:\android-dev\projects\restguard\lock-box.log'
function L($m){ "$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') $m" | Out-File -LiteralPath $log -Append -Encoding utf8 }
L 'start'
& $adb connect $d | Out-Null
$cfg = @'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <int name="unlockMin" value="10" />
    <string name="pin">1234</string>
    <int name="subject" value="0" />
    <long name="lastPopAt" value="0" />
    <long name="overlayUp" value="0" />
    <boolean name="autoboot" value="true" />
    <int name="grade" value="2" />
    <long name="nextPopUp" value="0" />
    <int name="delayMin" value="10" />
    <int name="required" value="99" />
    <boolean name="running" value="true" />
</map>
'@
$tmp = Join-Path $env:TEMP 'cfg-lock.xml'
[System.IO.File]::WriteAllText($tmp, $cfg.Replace([char]13+[char]10,[char]10), (New-Object System.Text.UTF8Encoding($false)))
& $adb -s $d shell "am force-stop com.family.restguard"
Start-Sleep -Seconds 1
& $adb -s $d push $tmp /data/local/tmp/cfg-lock.xml | Out-Null
& $adb -s $d shell "cat /data/local/tmp/cfg-lock.xml > /data/data/com.family.restguard/shared_prefs/cfg.xml"
& $adb -s $d shell "am startservice -n com.family.restguard/.QuizService"
Start-Sleep -Seconds 2
& $adb -s $d shell "am startservice -n com.family.restguard/.QuizService --es cmd pop"
L 'done'