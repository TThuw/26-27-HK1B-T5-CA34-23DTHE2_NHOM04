# GroupChat - MT05 TCP integration test (Windows PowerShell 5.1+)
# Run against the local test server on port 5000. Creates two unique test rooms.
# Does not edit source, delete data, stop the server or change system settings.
$ErrorActionPreference = 'Stop'
$clients = [System.Collections.Generic.List[object]]::new()
$tag = [Guid]::NewGuid().ToString('N').Substring(0,8)
$aName = "MT05-A-$tag"
$bName = "MT05-B-$tag"
$cName = "MT05-C-$tag"
$roomName1 = "MT05-Java-$tag"
$roomName2 = "MT05-DB-$tag"
$tc = 'SETUP'
$passed = 0
$failed = $false

function Check-Mt($condition, $description) {
    if (-not $condition) { throw $description }
}

function Open-MtClient {
    $tcp = [System.Net.Sockets.TcpClient]::new()
    try {
        $tcp.Connect('127.0.0.1', 5000)
        $tcp.ReceiveTimeout = 8000
        $tcp.SendTimeout = 8000
        $tcp.NoDelay = $true
        $stream = $tcp.GetStream()
        $encoding = [System.Text.UTF8Encoding]::new($false)
        $reader = [System.IO.StreamReader]::new($stream, $encoding)
        $writer = [System.IO.StreamWriter]::new($stream, $encoding)
        $writer.NewLine = "`n"
        $writer.AutoFlush = $true
        $peer = [PSCustomObject]@{ Tcp=$tcp; Reader=$reader; Writer=$writer }
        $clients.Add($peer)
        return $peer
    } catch {
        $tcp.Close()
        throw
    }
}

function Send-Mt($peer, $type, $data) {
    $rid = [Guid]::NewGuid().ToString()
    $json = @{type=$type; requestId=$rid; data=$data} | ConvertTo-Json -Depth 10 -Compress
    $peer.Writer.WriteLine($json)
    return $rid
}

function Read-MtRaw($peer) {
    $line = $peer.Reader.ReadLine()
    Check-Mt ($null -ne $line) 'Unexpected connection close while waiting for a frame'
    $frame = $line | ConvertFrom-Json
    Check-Mt ($null -ne $frame -and $null -ne $frame.type -and $null -ne $frame.data) "Invalid response: $line"
    return $frame
}

function Read-Mt($peer, $expected, $rid) {
    $frame = Read-MtRaw $peer
    Check-Mt ($frame.type -ceq $expected) "Expected $expected; received $($frame.type): $($frame | ConvertTo-Json -Compress -Depth 10)"
    Check-Mt ($frame.requestId -ceq $rid) "Wrong requestId: expected '$rid'; got '$($frame.requestId)'"
    return $frame
}

function Request-Mt($peer, $type, $data, $expected) {
    $rid = Send-Mt $peer $type $data
    return (Read-Mt $peer $expected $rid)
}

function Expect-MtError($peer, $type, $data, $code) {
    $frame = Request-Mt $peer $type $data 'ERROR'
    Check-Mt ($frame.data.code -ceq $code) "Expected error $code; got $($frame.data.code)"
}

function Check-MtMembers($frame, $room, $names) {
    Check-Mt ($frame.data.roomId -eq $room) 'Wrong room in member snapshot'
    $actual = @($frame.data.members)
    Check-Mt ($actual.Count -eq $names.Count) "Member count mismatch: expected $($names.Count); got $($actual.Count)"
    foreach ($name in $names) { Check-Mt ($actual -ccontains $name) "Missing member: $name" }
}

function List-MtMembers($peer, $room, $names) {
    $frame = Request-Mt $peer 'LIST_MEMBERS' @{roomId=$room} 'MEMBERS'
    Check-MtMembers $frame $room $names
}

function Expect-MtEvent($peer, $room, $event, $name, $members) {
    $frame = Read-Mt $peer 'ROOM_EVENT' $null
    Check-Mt ($frame.data.roomId -eq $room -and $frame.data.event -ceq $event -and $frame.data.nickname -ceq $name) "Unexpected room event: $($frame | ConvertTo-Json -Compress -Depth 10)"
    $snapshot = Read-Mt $peer 'MEMBERS' $null
    Check-MtMembers $snapshot $room $members
}

function Login-Mt($peer, $name) {
    $response = Request-Mt $peer 'LOGIN' @{nickname=$name} 'LOGIN_OK'
    Check-Mt ($response.data.nickname -ceq $name) 'Wrong logged-in nickname'
}

function Read-MtHistory($peer, $rid, $room) {
    $result = @()
    for ($batchIndex=0; $batchIndex -lt 20; $batchIndex++) {
        $frame = Read-Mt $peer 'HISTORY' $rid
        Check-Mt ($frame.data.roomId -eq $room) 'Wrong history room'
        Check-Mt ($frame.data.batchIndex -eq $batchIndex) 'Wrong history batch index'
        $batch = @($frame.data.messages)
        Check-Mt ($batch.Count -le 100) 'History batch exceeds 100 messages'
        foreach ($message in $batch) {
            Check-Mt ($message.roomId -eq $room) 'Cross-room history leak'
            if ($result.Count -gt 0) { Check-Mt ([long]$message.id -gt [long]$result[-1].id) 'Duplicate or unordered history ID' }
            $result += $message
        }
        if ($frame.data.done -eq $true) { return $result }
    }
    throw 'History did not complete within 20 batches'
}

function Get-MtHistory($peer, $room) {
    $rid = Send-Mt $peer 'GET_HISTORY' @{roomId=$room}
    Read-MtHistory $peer $rid $room
}

function Join-Mt($peer, $room, $names) {
    $rid = Send-Mt $peer 'JOIN_ROOM' @{roomId=$room}
    $joined = Read-Mt $peer 'JOIN_OK' $rid
    Check-MtMembers $joined $room $names
    Read-MtHistory $peer $rid $room
}

function Leave-Mt($peer, $room) {
    $reply = Request-Mt $peer 'LEAVE_ROOM' @{roomId=$room} 'LEAVE_OK'
    Check-Mt ($reply.data.roomId -eq $room) 'Wrong room in LEAVE_OK'
}

function Check-MtMessage($message, $room, $sender, $content) {
    Check-Mt ([long]$message.id -gt 0) 'Invalid message ID'
    Check-Mt ($message.roomId -eq $room -and $message.sender -ceq $sender -and $message.content -ceq $content) 'Message payload mismatch'
    Check-Mt (-not [string]::IsNullOrWhiteSpace([string]$message.timestamp)) 'Missing timestamp'
}

function Compare-MtHistory($actual, $expected) {
    Check-Mt ($actual.Count -eq $expected.Count) "History count mismatch: $($actual.Count) vs $($expected.Count)"
    for ($j=0; $j -lt $expected.Count; $j++) {
        foreach ($key in @('id','roomId','sender','content','timestamp')) {
            Check-Mt ($actual[$j].$key -ceq $expected[$j].$key) "History mismatch at message $j, field $key"
        }
    }
}

function Read-MtBroadcast($peer, $peerName, $room, $sent) {
    $messages = @()
    $seen = @{}
    for ($i=0; $i -lt $sent.Count; $i++) {
        $frame = Read-MtRaw $peer
        Check-Mt ($frame.type -ceq 'NEW_MESSAGE') "Expected NEW_MESSAGE; got $($frame.type)"
        $message = $frame.data
        Check-Mt ($sent.ContainsKey([string]$message.content)) "Unexpected content: $($message.content)"
        Check-Mt (-not $seen.ContainsKey([string]$message.content)) 'Duplicate live message'
        $description = $sent[[string]$message.content]
        Check-MtMessage $message $room $description.sender $message.content
        $expectedId = $null
        if ($description.sender -ceq $peerName) { $expectedId = $description.requestId }
        Check-Mt ($frame.requestId -ceq $expectedId) 'Wrong broadcast requestId'
        if ($messages.Count -gt 0) { Check-Mt ([long]$message.id -gt [long]$messages[-1].id) 'Unordered live messages' }
        $seen[[string]$message.content] = $true
        $messages += $message
    }
    return $messages
}

function Pass-Mt($description) {
    Write-Host "$tc PASS: $description" -ForegroundColor Green
}

try {
    Write-Host '=== MT05 TCP INTEGRATION TEST ===' -ForegroundColor Cyan
    Write-Host ('Time: ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz'))
    Write-Host "Endpoint: 127.0.0.1:5000 | Run: $tag"
    Write-Host 'Scope: real TCP localhost, not multi-machine LAN or server restart.'

    # 01: Malformed JSON and oversized wire frames, on independent sockets.
    $tc = 'TCP01'
    $bad = Open-MtClient
    $bad.Writer.WriteLine('{invalid-json}')
    $reply = Read-Mt $bad 'ERROR' $null
    Check-Mt ($reply.data.code -ceq 'BAD_REQUEST') 'Malformed JSON not rejected'
    Check-Mt ($null -eq ($bad.Reader.ReadLine())) 'Malformed socket was not closed'
    $bad.Tcp.Close()
    $large = Open-MtClient
    $large.Writer.WriteLine(('x' * 16385))
    $reply = Read-Mt $large 'ERROR' $null
    Check-Mt ($reply.data.code -ceq 'BAD_REQUEST') 'Oversized frame not rejected'
    Check-Mt ($null -eq ($large.Reader.ReadLine())) 'Oversized socket was not closed'
    $large.Tcp.Close()
    Pass-Mt 'Malformed JSON and oversized frames rejected'; $passed++

    # 02: Login validation, duplicate case-insensitive nickname and continued service.
    $tc = 'TCP02'
    $a = Open-MtClient; $b = Open-MtClient; $c = Open-MtClient
    Expect-MtError $a 'LIST_ROOMS' @{} 'NOT_LOGGED_IN'
    Expect-MtError $a 'LOGIN' @{nickname='   '} 'INVALID_NICKNAME'
    $a.Writer.WriteLine('{"type":"LOGIN","requestId":null,"data":{"nickname":"MT05-MissingID"}}')
    $reply = Read-Mt $a 'ERROR' $null
    Check-Mt ($reply.data.code -ceq 'BAD_REQUEST') 'Missing requestId not rejected'
    Login-Mt $a $aName
    Expect-MtError $a 'LOGIN' @{nickname='DuplicateLogin'} 'ALREADY_LOGGED_IN'
    Expect-MtError $b 'LOGIN' @{nickname=$aName.ToLowerInvariant()} 'NICKNAME_TAKEN'
    Login-Mt $b $bName; Login-Mt $c $cName
    Expect-MtError $a 'UNKNOWN' @{} 'BAD_REQUEST'
    Pass-Mt 'Login validation, nickname uniqueness, requestId and unknown command'; $passed++

    # 03: Create two rooms, duplicate normalization and lobby list.
    $tc = 'TCP03'
    $room1 = (Request-Mt $a 'CREATE_ROOM' @{roomName=$roomName1} 'CREATE_OK').data.roomId
    $room2 = (Request-Mt $c 'CREATE_ROOM' @{roomName=$roomName2} 'CREATE_OK').data.roomId
    Check-Mt ($room1 -gt 0 -and $room2 -gt 0 -and $room1 -ne $room2) 'Invalid room IDs'
    Expect-MtError $b 'CREATE_ROOM' @{roomName=('  ' + $roomName1.ToUpperInvariant() + '  ')} 'ROOM_NAME_TAKEN'
    $lobby = Request-Mt $b 'LIST_ROOMS' @{} 'ROOM_LIST'
    $listed1 = @($lobby.data.rooms | Where-Object { $_.roomId -eq $room1 -and $_.roomName -ceq $roomName1 -and $_.memberCount -eq 0 })
    $listed2 = @($lobby.data.rooms | Where-Object { $_.roomId -eq $room2 -and $_.roomName -ceq $roomName2 -and $_.memberCount -eq 0 })
    Check-Mt ($listed1.Count -eq 1 -and $listed2.Count -eq 1) 'Room list missing new empty room'
    $duplicates = @($lobby.data.rooms | Where-Object { $_.roomName -ieq $roomName1 })
    Check-Mt ($duplicates.Count -eq 1) 'Duplicate room created'
    Pass-Mt "Create/list rooms $room1 and $room2; duplicate name rejected"; $passed++

    # 04: Membership snapshots, duplicate join, access control and room isolation.
    $tc = 'TCP04'
    Check-Mt (@(Join-Mt $a $room1 @($aName)).Count -eq 0) 'New room has unexpected history'
    Check-Mt (@(Join-Mt $c $room2 @($cName)).Count -eq 0) 'New room has unexpected history'
    Check-Mt (@(Join-Mt $b $room1 @($aName,$bName)).Count -eq 0) 'New room has unexpected history'
    Expect-MtEvent $a $room1 'JOINED' $bName @($aName,$bName)
    Expect-MtError $b 'JOIN_ROOM' @{roomId=$room1} 'ALREADY_IN_ROOM'
    Expect-MtError $a 'JOIN_ROOM' @{roomId=$room2} 'ALREADY_IN_ROOM'
    Expect-MtError $c 'LIST_MEMBERS' @{roomId=$room1} 'NOT_IN_ROOM'
    Expect-MtError $c 'GET_HISTORY' @{roomId=$room1} 'NOT_IN_ROOM'
    Expect-MtError $c 'SEND_MESSAGE' @{roomId=$room1;content='Wrong room'} 'NOT_IN_ROOM'
    Expect-MtError $c 'LEAVE_ROOM' @{roomId=$room1} 'NOT_IN_ROOM'
    List-MtMembers $a $room1 @($aName,$bName)
    List-MtMembers $c $room2 @($cName)
    Pass-Mt 'Join, members, wrong-room requests and access control'; $passed++

    # 05: Content validation and proof that rejected messages were not persisted.
    $tc = 'TCP05'
    Expect-MtError $a 'SEND_MESSAGE' @{roomId=$room1;content='   '} 'INVALID_CONTENT'
    Expect-MtError $a 'SEND_MESSAGE' @{roomId=$room1;content=('x' * 1001)} 'INVALID_CONTENT'
    Expect-MtError $a 'SEND_MESSAGE' @{roomId=$room1;content=123} 'BAD_REQUEST'
    Expect-MtError $a 'SEND_MESSAGE' @{roomId=0;content='Bad room ID'} 'BAD_REQUEST'
    Check-Mt (@(Get-MtHistory $a $room1).Count -eq 0) 'Rejected message was persisted'
    List-MtMembers $b $room1 @($aName,$bName)
    Pass-Mt 'Blank, oversized, wrong-type content and invalid room ID rejected'; $passed++

    # 06: Real Vietnamese content, live broadcast, per-room isolation.
    $tc = 'TCP06'
    $unicode = 'Xin chào! Tin nhắn tiếng Việt: Đặng Minh Thư.'
    $first = (Request-Mt $a 'SEND_MESSAGE' @{roomId=$room1;content=$unicode} 'NEW_MESSAGE').data
    $copy = (Read-Mt $b 'NEW_MESSAGE' $null).data
    Check-MtMessage $first $room1 $aName $unicode
    Check-MtMessage $copy $room1 $aName $unicode
    Compare-MtHistory @($copy) @($first)
    $otherText = 'Tin riêng phòng DB - không được lẫn phòng'
    $other = (Request-Mt $c 'SEND_MESSAGE' @{roomId=$room2;content=$otherText} 'NEW_MESSAGE').data
    Check-MtMessage $other $room2 $cName $otherText
    # A correlated list reply after the broadcast is a barrier; leaked events fail Read-Mt.
    List-MtMembers $a $room1 @($aName,$bName)
    List-MtMembers $b $room1 @($aName,$bName)
    List-MtMembers $c $room2 @($cName)
    Pass-Mt 'UTF-8 round trip, same message ID, no cross-room delivery'; $passed++

    # 07: Interleaved TCP sends without waiting for replies, 5 each on distinct sockets.
    $tc = 'TCP07'
    $sent = @{}
    for ($i=1; $i -le 5; $i++) {
        $bodyA = "A-pipeline-$i"
        $bodyB = "B-pipeline-$i"
        $ridA = Send-Mt $a 'SEND_MESSAGE' @{roomId=$room1;content=$bodyA}
        $ridB = Send-Mt $b 'SEND_MESSAGE' @{roomId=$room1;content=$bodyB}
        $sent[$bodyA] = @{sender=$aName;requestId=$ridA}
        $sent[$bodyB] = @{sender=$bName;requestId=$ridB}
    }
    $batchA = @(Read-MtBroadcast $a $aName $room1 $sent)
    $batchB = @(Read-MtBroadcast $b $bName $room1 $sent)
    Compare-MtHistory $batchA $batchB
    $expected = @($first) + $batchA
    List-MtMembers $c $room2 @($cName)
    Pass-Mt '10 interleaved TCP messages, both clients receive exactly once in the same ID order'; $passed++

    # 08: Repeat history and compare every field against prior live responses.
    $tc = 'TCP08'
    for ($i=0; $i -lt 3; $i++) {
        Compare-MtHistory @(Get-MtHistory $a $room1) $expected
        Compare-MtHistory @(Get-MtHistory $b $room1) $expected
    }
    Compare-MtHistory @(Get-MtHistory $c $room2) @($other)
    Pass-Mt "Three history reloads per client; $($expected.Count) unique ordered room-1 messages"; $passed++

    # 09: Leave and rejoin with complete persisted history.
    $tc = 'TCP09'
    Leave-Mt $b $room1
    Expect-MtEvent $a $room1 'LEFT' $bName @($aName)
    Compare-MtHistory @(Join-Mt $b $room1 @($aName,$bName)) $expected
    Expect-MtEvent $a $room1 'JOINED' $bName @($aName,$bName)
    Pass-Mt 'Leave, updated members, rejoin and history'; $passed++

    # 10: Force TCP reset, verify disconnect event and reuse nickname within 3 seconds.
    $tc = 'TCP10'
    $b.Tcp.Client.LingerState = [System.Net.Sockets.LingerOption]::new($true,0)
    $b.Tcp.Close()
    Expect-MtEvent $a $room1 'DISCONNECTED' $bName @($aName)
    $b2 = Open-MtClient
    $loginOk = $false
    $deadline = [DateTime]::UtcNow.AddSeconds(3)
    do {
        $rid = Send-Mt $b2 'LOGIN' @{nickname=$bName}
        $reply = Read-MtRaw $b2
        Check-Mt ($reply.requestId -ceq $rid) 'Wrong re-login requestId'
        if ($reply.type -ceq 'LOGIN_OK') {
            Check-Mt ($reply.data.nickname -ceq $bName) 'Wrong re-login nickname'
            $loginOk = $true
        } else {
            Check-Mt ($reply.type -ceq 'ERROR' -and $reply.data.code -ceq 'NICKNAME_TAKEN') 'Unexpected error during nickname reuse'
            Start-Sleep -Milliseconds 150
        }
    } until ($loginOk -or [DateTime]::UtcNow -ge $deadline)
    Check-Mt $loginOk 'Nickname was not released within the 3-second test window'
    Pass-Mt 'TCP RST, DISCONNECTED, updated membership and nickname reuse'; $passed++

    # 11: Remaining clients still work and old/new messages remain readable.
    $tc = 'TCP11'
    $afterText = 'MT05 after disconnect'
    $after = (Request-Mt $a 'SEND_MESSAGE' @{roomId=$room1;content=$afterText} 'NEW_MESSAGE').data
    Check-MtMessage $after $room1 $aName $afterText
    Check-Mt ([long]$after.id -gt [long]$expected[-1].id) 'New message ID is not increasing'
    $expected += $after
    Compare-MtHistory @(Get-MtHistory $a $room1) $expected
    Compare-MtHistory @(Get-MtHistory $c $room2) @($other)
    List-MtMembers $c $room2 @($cName)
    Pass-Mt 'Server stays operational after disconnect; history preserved in both rooms'; $passed++

    # 12: Rapid join/leave on real TCP, each snapshot and history checked.
    $tc = 'TCP12'
    for ($i=0; $i -lt 5; $i++) {
        Compare-MtHistory @(Join-Mt $b2 $room1 @($aName,$bName)) $expected
        Expect-MtEvent $a $room1 'JOINED' $bName @($aName,$bName)
        Leave-Mt $b2 $room1
        Expect-MtEvent $a $room1 'LEFT' $bName @($aName)
    }
    List-MtMembers $a $room1 @($aName)
    List-MtMembers $c $room2 @($cName)
    $finalLobby = Request-Mt $b2 'LIST_ROOMS' @{} 'ROOM_LIST'
    Check-Mt (@($finalLobby.data.rooms | Where-Object {$_.roomId -eq $room1 -and $_.memberCount -eq 1}).Count -eq 1) 'Wrong final room-1 member count'
    Check-Mt (@($finalLobby.data.rooms | Where-Object {$_.roomId -eq $room2 -and $_.memberCount -eq 1}).Count -eq 1) 'Wrong final room-2 member count'
    Pass-Mt 'Five rapid join/leave cycles; final room counts and isolation'; $passed++

    Check-Mt ($passed -eq 12) 'Not all cases executed'
    Write-Host "`nALL 12 TCP TEST CASES PASSED ($passed/12)" -ForegroundColor Green
    Write-Host 'Restart, GUI and multi-machine LAN are separate checks.'
} catch {
    $failed = $true
    Write-Host "`nFAILED AT $tc | $passed/12 completed" -ForegroundColor Red
    Write-Host $_.Exception.Message -ForegroundColor Red
    Write-Host $_.ScriptStackTrace -ForegroundColor DarkYellow
} finally {
    foreach ($peer in $clients) { try { $peer.Tcp.Close() } catch {} }
}
if ($failed) { exit 1 }
