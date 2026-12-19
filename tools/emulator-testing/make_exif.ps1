Add-Type -AssemblyName System.Drawing
# A landscape picture (pixels 800 x 400) with a red band down its LEFT edge, marked "rotate 90 degrees clockwise to display" (EXIF orientation 6).
# Shown correctly it is a PORTRAIT picture (400 x 800) with the red band along the TOP.
$folder = Join-Path $PSScriptRoot 'out'
New-Item -ItemType Directory -Force $folder | Out-Null
$out = Join-Path $folder 'exif_test.jpg'
$bitmap = New-Object System.Drawing.Bitmap 800, 400
$graphics = [System.Drawing.Graphics]::FromImage($bitmap)
$graphics.Clear([System.Drawing.Color]::FromArgb(255, 30, 90, 200))
$graphics.FillRectangle([System.Drawing.Brushes]::Red, 0, 0, 120, 400)
$font = New-Object System.Drawing.Font 'Arial', 60, ([System.Drawing.FontStyle]::Bold)
$graphics.DrawString('EXIF 6', $font, [System.Drawing.Brushes]::White, 200, 140)
$item = [System.Runtime.Serialization.FormatterServices]::GetUninitializedObject([System.Drawing.Imaging.PropertyItem])
$item.Id = 0x0112
$item.Type = 3
$item.Len = 2
$item.Value = [byte[]](6, 0)
$bitmap.SetPropertyItem($item)
$bitmap.Save($out, [System.Drawing.Imaging.ImageFormat]::Jpeg)
$graphics.Dispose(); $bitmap.Dispose()
"made $out"
