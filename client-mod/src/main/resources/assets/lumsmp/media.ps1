# Windows'un ortak medya oturumunu okur (Spotify, Spotifast ve diğer oynatıcılar).
# Her saniye bir JSON satırı yazar; stdin'den toggle / next / prev alır; stdin kapanınca (oyun kapanınca) çıkar.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object Text.UTF8Encoding($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
Add-Type -AssemblyName System.Drawing
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await($operation, [Type]$type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    if (-not $task.Wait(4000)) { throw 'timeout' }
    $task.Result
}
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.IInputStream, Windows.Storage.Streams, ContentType = WindowsRuntime]
$asStream = [System.IO.WindowsRuntimeStreamExtensions].GetMethod('AsStreamForRead', [Type[]]@([Windows.Storage.Streams.IInputStream]))
$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]
$propsType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties]
$manager = Await ($managerType::RequestAsync()) $managerType

function Get-MusicSession {
    $all = @($manager.GetSessions())
    # Spotify ve türevleri öncelikli; yoksa çalan herhangi bir oynatıcı.
    $s = $all | Where-Object { $_.SourceAppUserModelId -match 'spot' } | Select-Object -First 1
    if (-not $s) { $s = $all | Where-Object { "$($_.GetPlaybackInfo().PlaybackStatus)" -eq 'Playing' } | Select-Object -First 1 }
    if (-not $s) { $s = $manager.GetCurrentSession() }
    $s
}

function Get-Art($thumbnail) {
    if (-not $thumbnail) { return $null }
    try {
        $stream = Await ($thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
        # PowerShell bu WinRT nesnesine aşırı yükleme seçemiyor; yöntem yansıma ile çağrılır.
        $net = $asStream.Invoke($null, @($stream))
        $source = [System.Drawing.Image]::FromStream($net)
        $small = New-Object System.Drawing.Bitmap 96, 96
        $g = [System.Drawing.Graphics]::FromImage($small)
        $g.InterpolationMode = 'HighQualityBicubic'
        $side = [Math]::Min($source.Width, $source.Height)
        $from = New-Object System.Drawing.Rectangle ([int](($source.Width - $side) / 2)), ([int](($source.Height - $side) / 2)), $side, $side
        $g.DrawImage($source, (New-Object System.Drawing.Rectangle 0, 0, 96, 96), $from, [System.Drawing.GraphicsUnit]::Pixel)
        $out = New-Object System.IO.MemoryStream
        $small.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
        $g.Dispose(); $small.Dispose(); $source.Dispose(); $net.Dispose()
        [Convert]::ToBase64String($out.ToArray())
    } catch { $null }
}

$lastKey = ''
$artTries = 0
# Console.In eşzamansız okumada bile bekletir; ham akış bekletmez.
$stdin = New-Object IO.StreamReader([Console]::OpenStandardInput())
$pending = $stdin.ReadLineAsync()
$next = [DateTime]::UtcNow
while ($true) {
    if ($pending.IsCompleted) {
        $command = $pending.Result
        if ($null -eq $command) { break }
        try {
            $s = Get-MusicSession
            if ($s) {
                switch ($command) {
                    'toggle' { $null = Await ($s.TryTogglePlayPauseAsync()) ([bool]) }
                    'next' { $null = Await ($s.TrySkipNextAsync()) ([bool]) }
                    'prev' { $null = Await ($s.TrySkipPreviousAsync()) ([bool]) }
                }
            }
        } catch { }
        $pending = $stdin.ReadLineAsync()
        $next = [DateTime]::UtcNow.AddMilliseconds(250)
    }
    if ([DateTime]::UtcNow -ge $next) {
        $next = [DateTime]::UtcNow.AddSeconds(1)
        $line = @{ title = '' }
        try {
            $s = Get-MusicSession
            if ($s) {
                $p = Await ($s.TryGetMediaPropertiesAsync()) $propsType
                $time = $s.GetTimelineProperties()
                $playing = "$($s.GetPlaybackInfo().PlaybackStatus)" -eq 'Playing'
                $position = $time.Position.TotalSeconds
                # Oynatıcılar konumu seyrek bildirir: aradaki süreyi ekle.
                if ($playing -and $time.LastUpdatedTime.Year -gt 2000) {
                    $position += [Math]::Max(0, ([DateTimeOffset]::Now - $time.LastUpdatedTime).TotalSeconds)
                }
                $line = @{ title = "$($p.Title)"; artist = "$($p.Artist)"; app = "$($s.SourceAppUserModelId)"; playing = $playing
                           position = [Math]::Round($position, 1); duration = [Math]::Round($time.EndTime.TotalSeconds, 1) }
                $key = "$($line.app)|$($line.title)|$($line.artist)"
                # Kapak resmi şarkı adından biraz sonra gelebilir: birkaç kez dene.
                if ($key -ne $lastKey) { $lastKey = $key; $artTries = 3; $line.art = '' }
                if ($artTries -gt 0) {
                    $art = Get-Art $p.Thumbnail
                    if ($art) { $line.art = $art; $artTries-- }
                }
            }
        } catch { }
        [Console]::Out.WriteLine((ConvertTo-Json $line -Compress))
        [Console]::Out.Flush()
    }
    Start-Sleep -Milliseconds 150
}
