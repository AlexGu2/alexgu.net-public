Add-Type -AssemblyName System.Drawing
$out = Join-Path $PSScriptRoot 'out\testmedia'
New-Item -ItemType Directory -Force $out | Out-Null
$random = New-Object System.Random 7
$jpeg = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
$quality = New-Object System.Drawing.Imaging.EncoderParameters 1
$quality.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter ([System.Drawing.Imaging.Encoder]::Quality), 85L

function New-Picture($path, $width, $height, $number) {
    $bitmap = New-Object System.Drawing.Bitmap $width, $height
    $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
    $hue1 = [System.Drawing.Color]::FromArgb(255, $random.Next(40, 230), $random.Next(40, 230), $random.Next(40, 230))
    $hue2 = [System.Drawing.Color]::FromArgb(255, $random.Next(40, 230), $random.Next(40, 230), $random.Next(40, 230))
    $brush = New-Object System.Drawing.Drawing2D.LinearGradientBrush ((New-Object System.Drawing.Point 0, 0), (New-Object System.Drawing.Point $width, $height), $hue1, $hue2)
    $graphics.FillRectangle($brush, 0, 0, $width, $height)
    $white = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(150, 255, 255, 255))
    $graphics.FillEllipse($white, [int]($width * 0.55), [int]($height * 0.1), [int]($width * 0.3), [int]($width * 0.3))
    $font = New-Object System.Drawing.Font 'Arial', ([int]($height / 5)), ([System.Drawing.FontStyle]::Bold)
    $graphics.DrawString("$number", $font, [System.Drawing.Brushes]::White, [int]($width * 0.08), [int]($height * 0.55))
    $bitmap.Save($path, $jpeg, $quality)
    $graphics.Dispose(); $bitmap.Dispose()
}

for ($n = 1; $n -le 60; $n++) {
    New-Picture (Join-Path $out ("full_$n.jpg")) 1200 900 $n
    New-Picture (Join-Path $out ("thumb_$n.jpg")) 300 300 $n
}
"made $((Get-ChildItem $out -Filter *.jpg).Count) pictures in $out"
