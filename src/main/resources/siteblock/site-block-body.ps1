# ---- 여기부터 본문 (행정누리가 위에 $domains, $dns, $noticeBase 를 넣어 내려준다) ----
$begin = '# >>> haengjeongnuli site-block'
$end = '# <<< haengjeongnuli site-block'
$hosts = Join-Path $env:SystemRoot 'System32\drivers\etc\hosts'
$policyKeys = @('HKLM:\SOFTWARE\Policies\Google\Chrome', 'HKLM:\SOFTWARE\Policies\Microsoft\Edge', 'HKLM:\SOFTWARE\Policies\Naver\Naver Whale')
$ffRoot = 'HKLM:\SOFTWARE\Policies\Mozilla\Firefox'
$ffBlock = "$ffRoot\WebsiteFilter\Block"
$taskName = 'HaengjeongnuliBlockNotice'
$workDir = Join-Path $env:ProgramData 'Haengjeongnuli'
$noticeFile = Join-Path $workDir 'block-notice.ps1'
$log = Join-Path $workDir 'site-block.log'
New-Item -ItemType Directory -Force -Path $workDir | Out-Null
$script:fails = New-Object System.Collections.Generic.List[string]

function Log([string]$text) {
    try { Add-Content -Path $log -Value ((Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + ' ' + $text) -Encoding UTF8 } catch { }
}

# 단계마다 따로 한다: 하나가 실패해도 나머지는 계속하고, 무엇이 실패했는지 보여 준다
function Step([string]$name, [scriptblock]$work) {
    try {
        $ErrorActionPreference = 'Stop'
        & $work
        Write-Host ('  [완료] ' + $name) -ForegroundColor Green
        Log ('완료 ' + $name)
    } catch {
        $msg = $_.Exception.Message
        $script:fails.Add($name + ': ' + $msg)
        Write-Host ('  [실패] ' + $name + ' - ' + $msg) -ForegroundColor Red
        Log ('실패 ' + $name + ' - ' + $msg)
    }
}

# hosts 파일 읽기·쓰기: 백신·다른 프로그램이 잠깐 붙잡고 있어도 되게, 함께 열기를 허용하고 몇 번 다시 해 본다
function Read-HostsLines {
    if (-not (Test-Path $hosts)) { return ,@() }
    for ($i = 0; $i -lt 8; $i++) {
        try {
            $fs = [System.IO.File]::Open($hosts, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite -bor [System.IO.FileShare]::Delete)
            try {
                $sr = New-Object System.IO.StreamReader($fs, [System.Text.Encoding]::Default, $true)
                $text = $sr.ReadToEnd()
                $sr.Close()
            } finally { $fs.Close() }
            return ,@($text -split "`r?`n")
        } catch { Start-Sleep -Milliseconds 500 }
    }
    throw 'hosts 파일을 읽지 못했습니다 (다른 프로그램이 붙잡고 있음)'
}

function Write-HostsLines($lines) {
    $tmp = Join-Path $workDir 'hosts.new'
    [System.IO.File]::WriteAllText($tmp, (($lines | Where-Object { $_ -ne $null }) -join "`r`n") + "`r`n", [System.Text.Encoding]::ASCII)
    $item = Get-Item $hosts -ErrorAction SilentlyContinue
    $wasReadOnly = $false
    if ($item -and $item.IsReadOnly) { $wasReadOnly = $true; $item.IsReadOnly = $false }
    $last = $null
    for ($i = 0; $i -lt 10; $i++) {
        try { [System.IO.File]::Copy($tmp, $hosts, $true); $last = $null; break } catch { $last = $_; Start-Sleep -Milliseconds 700 }
    }
    if ($wasReadOnly) { try { (Get-Item $hosts).IsReadOnly = $true } catch { } }
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    if ($last) {
        throw ('hosts 파일에 쓰지 못했습니다. Windows 보안(백신)이 hosts 파일을 보호하고 있을 수 있습니다. 브라우저 정책과 DNS 로는 막힙니다. (' + $last.Exception.Message + ')')
    }
}

function Strip-Hosts {
    $lines = Read-HostsLines
    $out = New-Object System.Collections.Generic.List[string]
    $skip = $false
    foreach ($l in $lines) {
        if ($l -eq $begin) { $skip = $true; continue }
        if ($l -eq $end) { $skip = $false; continue }
        if (-not $skip) { $out.Add($l) }
    }
    return ,$out
}

function Finish([string]$okText) {
    Write-Host ''
    if ($script:fails.Count -eq 0) {
        Write-Host $okText -ForegroundColor Green
    } else {
        Write-Host ('실패한 단계가 ' + $script:fails.Count + '개 있습니다. 아래 내용을 행정누리 관리자에게 알려 주세요.') -ForegroundColor Red
        foreach ($f in $script:fails) { Write-Host ('  - ' + $f) -ForegroundColor Red }
    }
    Write-Host ('기록: ' + $log)
    Read-Host '끝내려면 Enter'
}

# 지금 상태 점검: 브라우저 정책·hosts·이름 풀이·안내 프로그램·DNS (아무것도 바꾸지 않는다)
function Show-Status {
    Write-Host ''
    Write-Host '== 지금 상태 ==' -ForegroundColor Cyan
    $okAll = $true
    if ($domains.Count -eq 0) {
        Write-Host '  [문제] 이 스크립트의 차단 목록이 비어 있습니다. 행정누리 시스템 관리 > 유해사이트 차단에서 "기본 차단 목록 넣기"를 누른 뒤 스크립트를 다시 받으세요' -ForegroundColor Red
        $okAll = $false
    } else {
        Write-Host ("  이 스크립트의 차단 목록: 도메인 " + $domains.Count + '개')
    }
    foreach ($k in $policyKeys) {
        $n = 0
        if (Test-Path "$k\URLBlocklist") { $n = @((Get-Item "$k\URLBlocklist").Property).Count }
        $name = Split-Path $k -Leaf
        if ($n -gt 0) { Write-Host ("  [정상] $name 차단 목록 $n" + '개') -ForegroundColor Green }
        else { Write-Host "  [없음] $name 차단 목록 (브라우저 정책이 없습니다)" -ForegroundColor Red; $okAll = $false }
    }
    $ffn = 0
    if (Test-Path $ffBlock) { $ffn = @((Get-Item $ffBlock).Property).Count }
    if ($ffn -gt 0) { Write-Host ("  [정상] Firefox 차단 목록 $ffn" + '개') -ForegroundColor Green } else { Write-Host '  [없음] Firefox 차단 목록' -ForegroundColor Yellow }
    $h = @()
    try { $h = Read-HostsLines } catch { Write-Host '  [확인 못함] hosts 파일을 읽지 못했습니다' -ForegroundColor Yellow }
    if ($h -contains $begin) { Write-Host '  [정상] hosts 파일에 차단 목록이 있습니다' -ForegroundColor Green } else { Write-Host '  [없음] hosts 파일 차단 목록' -ForegroundColor Red; $okAll = $false }
    if ($domains.Count -gt 0) {
        $test = $domains[0]
        try {
            $ips = @([System.Net.Dns]::GetHostAddresses($test) | ForEach-Object { $_.IPAddressToString })
            if ($ips -contains '127.0.0.1') { Write-Host "  [정상] $test 를 이 PC(127.0.0.1)로 돌립니다" -ForegroundColor Green }
            else { Write-Host ("  [문제] $test 가 실제 주소(" + ($ips -join ', ') + ')로 풀립니다. 관리자 권한으로 다시 적용하세요') -ForegroundColor Red; $okAll = $false }
        } catch { Write-Host "  [정상] $test 주소를 찾지 못합니다 (막힘)" -ForegroundColor Green }
    }
    try { $c = New-Object System.Net.Sockets.TcpClient; $c.Connect('127.0.0.1', 80); $c.Close(); Write-Host '  [정상] 차단 안내 프로그램이 켜져 있습니다' -ForegroundColor Green }
    catch { Write-Host '  [꺼짐] 차단 안내 프로그램 (차단은 되지만 안내 화면 대신 "연결할 수 없음"이 뜹니다)' -ForegroundColor Yellow }
    foreach ($a in @(Get-NetAdapter -ErrorAction SilentlyContinue | Where-Object { $_.Status -eq 'Up' })) {
        $sv = @((Get-DnsClientServerAddress -InterfaceIndex $a.ifIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue).ServerAddresses)
        Write-Host ("  DNS " + $a.Name + ': ' + $(if ($sv.Count) { $sv -join ', ' } else { '자동' }))
    }
    $open = @(Get-Process -Name chrome, msedge, whale, firefox -ErrorAction SilentlyContinue | Select-Object -ExpandProperty ProcessName -Unique)
    if ($open.Count -gt 0) { Write-Host ('  [주의] 열려 있는 브라우저: ' + ($open -join ', ') + ' — 모두 닫았다가 다시 열어야 차단 정책을 읽습니다') -ForegroundColor Yellow }
    Write-Host ''
    if ($okAll) { Write-Host '차단이 적용되어 있습니다.' -ForegroundColor Green } else { Write-Host '빨간 항목이 있습니다. 이 화면을 찍어 행정누리 관리자에게 보내 주세요.' -ForegroundColor Red }
}

if ($Check) {
    Show-Status
    Read-Host '끝내려면 Enter'
    exit
}

Log ('시작 ' + $(if ($Remove) { '되돌리기' } else { '적용' }) + ', 도메인 ' + $domains.Count + '개')
Write-Host ''

if ($Remove) {
    Write-Host '유해사이트 차단을 풉니다...'
    Step '브라우저 차단 정책 지우기' {
        foreach ($k in $policyKeys) {
            if (Test-Path "$k\URLBlocklist") { Remove-Item "$k\URLBlocklist" -Recurse -Force }
            if (Test-Path $k) {
                Remove-ItemProperty -Path $k -Name DnsOverHttpsMode -ErrorAction SilentlyContinue
                Remove-ItemProperty -Path $k -Name BackgroundModeEnabled -ErrorAction SilentlyContinue
                Remove-ItemProperty -Path $k -Name StartupBoostEnabled -ErrorAction SilentlyContinue
            }
        }
        if (Test-Path "$ffRoot\WebsiteFilter") { Remove-Item "$ffRoot\WebsiteFilter" -Recurse -Force }
        if (Test-Path "$ffRoot\DNSOverHTTPS") { Remove-Item "$ffRoot\DNSOverHTTPS" -Recurse -Force }
    }
    Step 'hosts 파일 되돌리기' {
        $kept = Strip-Hosts
        Write-HostsLines $kept
    }
    Step '차단 안내 프로그램 지우기' {
        Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
        Remove-Item $noticeFile -Force -ErrorAction SilentlyContinue
    }
    Step 'DNS 를 원래대로 (자동)' {
        foreach ($a in @(Get-NetAdapter | Where-Object { $_.Status -eq 'Up' })) {
            try { Set-DnsClientServerAddress -InterfaceIndex $a.ifIndex -ResetServerAddresses -ErrorAction Stop } catch { Log ('DNS 되돌리기 건너뜀 ' + $a.Name) }
        }
        Clear-DnsClientCache
    }
    Finish '유해사이트 차단을 풀었습니다. 브라우저를 모두 닫았다가 다시 여세요.'
    exit
}

if ($domains.Count -eq 0) {
    Write-Host '차단 목록이 비어 있어 적용할 것이 없습니다.' -ForegroundColor Red
    Write-Host '행정누리 시스템 관리 > 유해사이트 차단에서 "기본 차단 목록 넣기"를 누른 뒤 이 스크립트를 다시 받아 실행하세요.' -ForegroundColor Red
    Log '중단: 차단 목록이 비어 있음'
    Read-Host '끝내려면 Enter'
    exit
}
Write-Host '유해사이트 차단을 적용합니다...'

# 1) 가장 중요한 것부터: 크롬·엣지·웨일에서 목록의 사이트(하위 주소 포함) 막기, DNS-over-HTTPS 끄기
Step '크롬·엣지·웨일 차단 정책' {
    foreach ($k in $policyKeys) {
        New-Item -Path $k -Force | Out-Null
        Set-ItemProperty -Path $k -Name DnsOverHttpsMode -Value 'off' -Type String
        # 창을 닫아도 뒤에서 계속 도는 기능을 끈다 (그래야 다시 열 때 새 정책을 읽는다)
        Set-ItemProperty -Path $k -Name BackgroundModeEnabled -Value 0 -Type DWord
        if ($k -like '*Edge') { Set-ItemProperty -Path $k -Name StartupBoostEnabled -Value 0 -Type DWord }
        if (Test-Path "$k\URLBlocklist") { Remove-Item "$k\URLBlocklist" -Recurse -Force }
        New-Item -Path "$k\URLBlocklist" -Force | Out-Null
        $i = 1
        foreach ($d in $domains) { New-ItemProperty -Path "$k\URLBlocklist" -Name "$i" -Value $d -PropertyType String -Force | Out-Null; $i++ }
    }
}

# 2) Firefox
Step 'Firefox 차단 정책' {
    if (Test-Path "$ffRoot\WebsiteFilter") { Remove-Item "$ffRoot\WebsiteFilter" -Recurse -Force }
    New-Item -Path $ffBlock -Force | Out-Null
    $i = 1
    foreach ($d in $domains) {
        New-ItemProperty -Path $ffBlock -Name "$i" -Value "*://$d/*" -PropertyType String -Force | Out-Null; $i++
        New-ItemProperty -Path $ffBlock -Name "$i" -Value "*://*.$d/*" -PropertyType String -Force | Out-Null; $i++
    }
    New-Item -Path "$ffRoot\DNSOverHTTPS" -Force | Out-Null
    Set-ItemProperty -Path "$ffRoot\DNSOverHTTPS" -Name Enabled -Value 0 -Type DWord
    Set-ItemProperty -Path "$ffRoot\DNSOverHTTPS" -Name Locked -Value 1 -Type DWord
}

# 3) hosts 파일: 다른 브라우저·프로그램도 목록의 사이트를 이 PC(127.0.0.1)로
Step 'hosts 파일' {
    try { [System.IO.File]::WriteAllLines("$hosts.haengjeongnuli.bak", [string[]](Read-HostsLines)) } catch { Log ('hosts 백업 건너뜀 ' + $_.Exception.Message) }
    $kept = Strip-Hosts
    $kept.Add($begin)
    foreach ($d in $domains) { $kept.Add("127.0.0.1 $d"); $kept.Add("127.0.0.1 www.$d") }
    $kept.Add($end)
    Write-HostsLines $kept
}

# 4) 차단 안내 프로그램: 이 PC 의 80 번(http)으로 온 접속을 행정누리 차단 안내 화면으로 (127.0.0.1 에서만 받음)
$notice = @'
$base = '__BASE__'
$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 80)
try { $listener.Start() } catch { exit 1 }
while ($true) {
    $client = $listener.AcceptTcpClient()
    try {
        $client.ReceiveTimeout = 3000
        $stream = $client.GetStream()
        $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::ASCII)
        $site = ''
        $line = $reader.ReadLine()
        while ($line) {
            $line = $reader.ReadLine()
            if ($line -match '^[Hh]ost:\s*([A-Za-z0-9.\-]+)') { $site = $Matches[1] }
        }
        $loc = $base + '/site-blocked?site=' + [Uri]::EscapeDataString($site)
        $resp = "HTTP/1.1 302 Found`r`nLocation: $loc`r`nCache-Control: no-store`r`nContent-Length: 0`r`nConnection: close`r`n`r`n"
        $bytes = [System.Text.Encoding]::ASCII.GetBytes($resp)
        $stream.Write($bytes, 0, $bytes.Length)
    } catch { } finally { $client.Close() }
}
'@
$script:noticeOk = $false
Step '차단 안내 프로그램' {
    Set-Content -Path $noticeFile -Value $notice.Replace('__BASE__', $noticeBase) -Encoding UTF8
    $action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument ('-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File "' + $noticeFile + '"')
    $trigger = New-ScheduledTaskTrigger -AtStartup
    $principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
    $settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
    Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
    Stop-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
    Start-ScheduledTask -TaskName $taskName
    Start-Sleep -Seconds 2
    try { $c = New-Object System.Net.Sockets.TcpClient; $c.Connect('127.0.0.1', 80); $script:noticeOk = $true; $c.Close() } catch { }
    if (-not $script:noticeOk) { Write-Host '    (80 번 포트를 다른 프로그램이 쓰고 있으면 안내 화면은 뜨지 않지만 차단은 됩니다)' -ForegroundColor Yellow }
}

# 5) 거르는 DNS: 네트워크 장치마다 따로 (VPN·가상 장치에서 실패해도 나머지는 바꾼다)
if ($dns.Count -gt 0) {
    Step ('거르는 DNS (' + ($dns -join ', ') + ')') {
        $changed = 0
        foreach ($a in @(Get-NetAdapter | Where-Object { $_.Status -eq 'Up' })) {
            try { Set-DnsClientServerAddress -InterfaceIndex $a.ifIndex -ServerAddresses $dns -ErrorAction Stop; $changed++ }
            catch { Log ('DNS 건너뜀 ' + $a.Name + ' - ' + $_.Exception.Message) }
        }
        if ($changed -eq 0) { throw '바꿀 수 있는 네트워크 장치가 없습니다.' }
    }
}

Step 'DNS 기록 비우기' { Clear-DnsClientCache }

# 열려 있는 브라우저는 옛 정책을 쓰므로 닫았다가 다시 열어야 한다
$open = @(Get-Process -Name chrome, msedge, whale, firefox -ErrorAction SilentlyContinue)
if ($open.Count -gt 0) {
    Write-Host ''
    Write-Host ('열려 있는 브라우저: ' + (($open | Select-Object -ExpandProperty ProcessName -Unique) -join ', ')) -ForegroundColor Yellow
    $ans = Read-Host '차단을 바로 적용하려면 브라우저를 닫아야 합니다. 지금 닫을까요? 쓰던 글은 먼저 저장하세요 (Y/N)'
    if ($ans -match '^[Yy예]') {
        Step '브라우저 닫기' { $open | Stop-Process -Force -ErrorAction SilentlyContinue; Start-Sleep -Seconds 2 }
    } else {
        Write-Host '  브라우저를 모두 닫았다가 다시 열면 차단이 적용됩니다.' -ForegroundColor Yellow
    }
}

Show-Status

Finish ('차단을 적용했습니다. 막은 도메인 ' + $domains.Count + '개. 브라우저 창을 모두 닫았다가 다시 열고, 주소창에 chrome://policy 를 넣어 URLBlocklist 가 보이는지 확인하세요. 그다음 행정누리 안티바이러스 프로그램 화면에서 "설치했습니다"를 누르세요. 나중에 상태만 보려면 이 파일을 -Check 를 붙여 실행하세요.')
