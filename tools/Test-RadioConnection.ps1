# One snapshot. No PIN, session, retries or changes to the radio.
[CmdletBinding()]
param([Parameter(Mandatory)][ipaddress]$Address)

if ($Address.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork) {
    throw 'Specify the IPv4 address shown on the radio.'
}
$result = [ordered]@{
    Time = (Get-Date).ToString('o')
    Address = $Address.ToString()
    Ping = 'No reply'
    Discovery = 'No reply'
    Tcp80 = 'Unknown'
    DeviceHttp = 'No response'
}

$ping = [Net.NetworkInformation.Ping]::new()
try {
    $reply = $ping.Send($Address, 1500)
    $result.Ping = if ($reply.Status -eq 'Success') { "$($reply.RoundtripTime) ms" } else { "$($reply.Status)" }
} catch {
    $result.Ping = $_.Exception.GetBaseException().Message
} finally {
    $ping.Dispose()
}

# Ask only this receiver. Some radios answer multicast discovery only.
$udp = [Net.Sockets.UdpClient]::new()
try {
    $udp.Connect($Address, 1900)
    $udp.Client.ReceiveTimeout = 3000
    $target = 'urn:schemas-frontier-silicon-com:undok:fsapi:1'
    $request = "M-SEARCH * HTTP/1.1`r`nHOST: 239.255.255.250:1900`r`nMAN: `"ssdp:discover`"`r`nMX: 1`r`nST: $target`r`n`r`n"
    $bytes = [Text.Encoding]::ASCII.GetBytes($request)
    [void]$udp.Send($bytes, $bytes.Length)
    $from = [Net.IPEndPoint]::new([ipaddress]::Any, 0)
    $response = [Text.Encoding]::ASCII.GetString($udp.Receive([ref]$from))
    if ($response -match '(?im)^ST:\s*urn:schemas-frontier-silicon-com:undok:fsapi:1\s*$') {
        $result.Discovery = 'FSAPI advertised'
    } else {
        $result.Discovery = 'Other UDP reply'
    }
} catch {
    $result.Discovery = $_.Exception.GetBaseException().Message
} finally {
    $udp.Dispose()
}

# One direct connection. curl exit 28 before time_connect means the TCP handshake timed out.
$timings = curl.exe --silent --noproxy '*' --connect-timeout 4 --max-time 8 --output NUL `
    --write-out '%{time_connect} %{http_code}' "http://$Address/device"
$code = $LASTEXITCODE
if ($timings -match '^([0-9.]+) (\d{3})$') {
    $result.Tcp80 = if ($Matches[2] -ne '000' -or [double]$Matches[1] -gt 0) {
        "Connected in $($Matches[1]) s"
    } elseif ($code -eq 28) { 'Timed out' } else { "Failed (curl $code)" }
    if ($Matches[2] -ne '000') { $result.DeviceHttp = "HTTP $($Matches[2])" }
    if ($code) { $result.DeviceHttp += " (curl $code)" }
}
[pscustomobject]$result
