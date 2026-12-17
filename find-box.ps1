# 自动发现机顶盒：扫描 192.168.0.1-254 的 5555 端口，命中后用 adb 校验型号
$adb = 'C:\Users\user\platform-tools\adb.exe'
$out = 'D:\android-dev\projects\restguard\device-ip.txt'
$found = ''
$clients = @(); $ips = @()
foreach ($i in 1..254) {
  $ip = "192.168.0.$i"
  try { $c = New-Object Net.Sockets.TcpClient; $c.BeginConnect($ip, 5555, $null, $null) | Out-Null; $clients += $c; $ips += $ip } catch {}
}
Start-Sleep -Milliseconds 1500
for ($k = 0; $k -lt $clients.Count; $k++) {
  $ok = $false
  try { if ($clients[$k].Connected) { $ok = $true } } catch {}
  $clients[$k].Close()
  if (-not $ok) { continue }
  $ip = $ips[$k]
  & $adb connect ($ip + ':5555') 2>&1 | Out-Null
  Start-Sleep -Milliseconds 800
  $model = ((& $adb -s ($ip + ':5555') shell 'getprop ro.product.model' 2>&1) -join '')
  if ($model -match 'Hi3798') { $found = $ip; break }
}
if ($found) { [IO.File]::WriteAllText($out, $found, (New-Object Text.UTF8Encoding($false))); Write-Output ('FOUND=' + $found) }
else { Write-Output 'NOTFOUND' }