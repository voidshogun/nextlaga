# Renders EPL Match Center "Quiet Modern" mockups as PNGs (2x scale).
# Pure GDI+ - no browser required. Run: powershell -ExecutionPolicy Bypass -File render.ps1
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$root     = Split-Path -Parent $MyInvocation.MyCommand.Path
$crestDir = (Resolve-Path (Join-Path $root '..\..\app\src\main\res\drawable-nodpi')).Path
$S = 2

# ---------- palette ----------
function C([int]$r,[int]$g,[int]$b,[int]$a=255){ [System.Drawing.Color]::FromArgb($a,$r,$g,$b) }
$paper  = C 0xF3 0xEF 0xE5
$ink    = C 0x1B 0x18 0x12
$inksoft= C 0x8C 0x84 0x71
$frameC = C 0x10 0x10 0x13
$bg     = C 0x06 0x0B 0x16
$surf   = C 0x0E 0x16 0x26
$high   = C 0x1D 0x2B 0x45
$accent = C 0x6E 0xA8 0xFF
$txt    = C 0xF5 0xF8 0xFD
$muted  = C 0x9A 0xAA 0xC6
$live   = C 0xFF 0x5C 0x6E
$livebg = C 0x33 0x16 0x22
$warn   = C 0xFF 0xC6 0x5C
$white  = C 255 255 255

function Lerp($c1,$c2,$t){
  C ([int]($c1.R+(($c2.R-$c1.R)*$t))) ([int]($c1.G+(($c2.G-$c1.G)*$t))) ([int]($c1.B+(($c2.B-$c1.B)*$t)))
}
function CA($c,[int]$a){ C $c.R $c.G $c.B $a }

# ---------- fonts (pixel units) ----------
function F([string]$fam,[float]$px,[string]$style){ New-Object System.Drawing.Font($fam,$px,([System.Drawing.FontStyle]::$style),[System.Drawing.GraphicsUnit]::Pixel) }
$f08  = F 'Segoe UI' 8  'Regular'
$f085 = F 'Segoe UI' 8.5 'Regular'
$f085b= F 'Segoe UI' 8.5 'Bold'
$f09  = F 'Segoe UI' 9  'Regular'
$f09b = F 'Segoe UI' 9  'Bold'
$f095 = F 'Segoe UI' 9.5 'Regular'
$f095b= F 'Segoe UI' 9.5 'Bold'
$f10  = F 'Segoe UI' 10 'Regular'
$f10b = F 'Segoe UI' 10 'Bold'
$f105 = F 'Segoe UI' 10.5 'Regular'
$f11  = F 'Segoe UI' 11 'Regular'
$f11b = F 'Segoe UI' 11 'Bold'
$f12  = F 'Segoe UI' 12 'Regular'
$f12b = F 'Segoe UI' 12 'Bold'
$f13b = F 'Segoe UI' 13 'Bold'
$f135 = F 'Segoe UI Semibold' 19 'Regular'
$f17  = F 'Segoe UI Semibold' 17 'Regular'
$f30  = F 'Segoe UI Semibold' 30 'Regular'
$f34l = F 'Segoe UI Light' 34 'Regular'
$f47l = F 'Segoe UI Light' 47 'Regular'
$f9m  = F 'Consolas' 9  'Bold'
$f9mr = F 'Consolas' 9 'Regular'
$f10m = F 'Consolas' 10 'Regular'
$f10mb= F 'Consolas' 10 'Bold'

# ---------- crest cache ----------
$crestCache = @{}
function CrestImg([string]$id){
  if (-not $crestCache.ContainsKey($id)) {
    $p = Join-Path $crestDir ("badge_" + $id + ".png")
    $crestCache[$id] = [System.Drawing.Image]::FromFile($p)
  }
  $crestCache[$id]
}

# ---------- canvas state ----------
$script:bmp = $null; $script:g = $null
$script:dry = $false
$script:bnavY = 0

function Canvas([int]$w,[int]$h){
  $script:bmp = New-Object System.Drawing.Bitmap ($w*$S),($h*$S)
  $script:g = [System.Drawing.Graphics]::FromImage($script:bmp)
  $script:g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
  $script:g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
  $script:g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
  $script:g.ScaleTransform($S,$S)
  $script:g.Clear($paper)
  $dotBr = New-Object System.Drawing.SolidBrush (CA $ink 22)
  for($yy=10;$yy -lt $h;$yy+=22){ for($xx=10;$xx -lt $w;$xx+=22){
    $script:g.FillEllipse($dotBr,$xx,$yy,1.4,1.4)
  } }
  $dotBr.Dispose()
}

function SavePng([string]$name){
  $p = Join-Path $root $name
  $script:bmp.Save($p,[System.Drawing.Imaging.ImageFormat]::Png)
  $script:g.Dispose(); $script:bmp.Dispose()
  Write-Output ("saved " + $name)
}

# ---------- primitives ----------
function RRPath([float]$x,[float]$y,[float]$w,[float]$h,[float]$r){
  $path = New-Object System.Drawing.Drawing2D.GraphicsPath
  $d = $r*2
  $path.AddArc($x, $y, $d, $d, 180, 90)
  $path.AddArc($x+$w-$d, $y, $d, $d, 270, 90)
  $path.AddArc($x+$w-$d, $y+$h-$d, $d, $d, 0, 90)
  $path.AddArc($x, $y+$h-$d, $d, $d, 90, 90)
  $path.CloseFigure()
  $path
}
function FillRR([float]$x,[float]$y,[float]$w,[float]$h,[float]$r,$c){
  if($script:dry){ return }
  $p = RRPath $x $y $w $h $r
  $b = New-Object System.Drawing.SolidBrush $c
  $script:g.FillPath($b,$p); $b.Dispose(); $p.Dispose()
}
function StrokeRR([float]$x,[float]$y,[float]$w,[float]$h,[float]$r,$c,[float]$pen){
  if($script:dry){ return }
  $p = RRPath $x $y $w $h $r
  $pen2 = New-Object System.Drawing.Pen ($c,$pen)
  $script:g.DrawPath($pen2,$p); $pen2.Dispose(); $p.Dispose()
}
function FillRect([float]$x,[float]$y,[float]$w,[float]$h,$c){
  if($script:dry){ return }
  $b = New-Object System.Drawing.SolidBrush $c
  $script:g.FillRectangle($b,$x,$y,$w,$h); $b.Dispose()
}
function Txt([string]$s,$font,$c,[float]$x,[float]$y,[float]$w,[string]$ha,[string]$va){
  if($script:dry){ return }
  $sf = New-Object System.StringFormat
  $sf.Alignment = [System.Drawing.StringAlignment]::$ha
  $sf.LineAlignment = [System.Drawing.StringAlignment]::$va
  $sf.Trimming = [System.Drawing.StringTrimming]::EllipsisChar
  $b = New-Object System.Drawing.SolidBrush $c
  $rect = New-Object System.Drawing.RectangleF ($x,$y,$w,([float]($font.Size*2.2)))
  $script:g.DrawString($s,$font,$b,$rect,$sf)
  $b.Dispose(); $sf.Dispose()
}
function Crest([string]$id,[float]$x,[float]$y,[float]$size){
  if($script:dry){ return }
  $img = CrestImg $id
  $rect = New-Object System.Drawing.RectangleF ($x,$y,$size,$size)
  $script:g.DrawImage($img,$rect)
}
function Dot([float]$x,[float]$y,[float]$d,$c){
  if($script:dry){ return }
  $b = New-Object System.Drawing.SolidBrush $c
  $script:g.FillEllipse($b,$x,$y,$d,$d); $b.Dispose()
}
function Line([float]$x1,[float]$y1,[float]$x2,[float]$y2,$c,[float]$pw){
  if($script:dry){ return }
  $pen = New-Object System.Drawing.Pen ($c,$pw)
  $pen.StartCap='Round'; $pen.EndCap='Round'
  $script:g.DrawLine($pen,$x1,$y1,$x2,$y2); $pen.Dispose()
}
function Arc([float]$x,[float]$y,[float]$w,[float]$h,[float]$st,[float]$sw,$c,[float]$pw){
  if($script:dry){ return }
  $pen = New-Object System.Drawing.Pen ($c,$pw)
  $pen.StartCap='Round'; $pen.EndCap='Round'
  $script:g.DrawArc($pen,$x,$y,$w,$h,$st,$sw); $pen.Dispose()
}
function Poly([string]$kind,[float]$x,[float]$y,[float]$s,$c,[bool]$fill,[float]$pw){
  if($script:dry){ return }
  $pen = New-Object System.Drawing.Pen ($c,$pw); $pen.StartCap='Round'; $pen.EndCap='Round'; $pen.LineJoin='Round'
  $b = New-Object System.Drawing.SolidBrush $c
  $pts = @()
  switch($kind){
    'star' { for($i=0;$i -lt 10;$i++){ $a=[Math]::PI/5*$i - [Math]::PI/2; $rr= if($i%2 -eq 0){$s*0.5}else{$s*0.21}; $pts += [System.Drawing.PointF]::new($x+$s/2+[float][Math]::Cos($a)*$rr, $y+$s/2+[float][Math]::Sin($a)*$rr) } }
    'bolt' { $pts = [System.Drawing.PointF]::new($x+$s*0.6,$y),[System.Drawing.PointF]::new($x+$s*0.2,$y+$s*0.58),[System.Drawing.PointF]::new($x+$s*0.48,$y+$s*0.58),[System.Drawing.PointF]::new($x+$s*0.4,$y+$s),[System.Drawing.PointF]::new($x+$s*0.8,$y+$s*0.42),[System.Drawing.PointF]::new($x+$s*0.5,$y+$s*0.42) }
    'play' { $pts = [System.Drawing.PointF]::new($x+$s*0.28,$y+$s*0.18),[System.Drawing.PointF]::new($x+$s*0.28,$y+$s*0.82),[System.Drawing.PointF]::new($x+$s*0.82,$y+$s*0.5) }
  }
  if($kind -eq 'star'){ if($fill){$script:g.FillPolygon($b,$pts)}else{$script:g.DrawPolygon($pen,$pts)} }
  else { $script:g.FillPolygon($b,$pts) }
  $pen.Dispose(); $b.Dispose()
}
function Icon([string]$name,[float]$x,[float]$y,[float]$s,$c,[float]$pw){
  $u = $s/24.0
  function L([float]$a,[float]$b2,[float]$cx,[float]$d2){ Line ($x+$a*$u) ($y+$b2*$u) ($x+$cx*$u) ($y+$d2*$u) $c $pw }
  function ARC([float]$a,[float]$b2,[float]$cx,[float]$d2,[float]$st,[float]$sw){ Arc ($x+$a*$u) ($y+$b2*$u) ($cx*$u) ($d2*$u) $st $sw $c $pw }
  switch($name){
    'refresh'{ ARC 3.5 3.5 17 17 -30 300; Poly 'play' ($x+19*$u) ($y+1*$u) (6*$u) $c $true 1 }
    'home'   { L 3 11 12 3; L 12 3 21 11; L 21 11 21 20; L 21 20 15.5 20; L 15.5 20 15.5 14.5; L 15.5 14.5 8.5 14.5; L 8.5 14.5 8.5 20; L 8.5 20 3 20; L 3 20 3 11 }
    'cal'    { StrokeRR ($x+3*$u) ($y+5*$u) (18*$u) (16*$u) (3*$u) $c $pw; L 16 3 16 7; L 8 3 8 7; L 3 10.5 21 10.5 }
    'cup'    { ARC 6.5 3.5 11 11 0 360; L 8.8 13.2 7.8 20.5; L 7.8 20.5 12 18.3; L 12 18.3 16.2 20.5; L 16.2 20.5 15.2 13.2 }
    'star'   { Poly 'star' $x $y $s $c $false $pw }
    'gear'   { L 4 7 13 7; L 17.5 7 20 7; ARC 13.1 4.6 4.8 4.8 0 360; L 4 17 7 17; L 11.5 17 20 17; ARC 7.1 14.6 4.8 4.8 0 360 }
    'back'   { L 19 12 5 12; L 5 12 11 6; L 5 12 11 18 }
    'ok'     { ARC 3 3 18 18 0 360; L 8 12.5 10.7 15.2; L 10.7 15.2 16 9.5 }
    'key'    { ARC 3.5 9.5 9 9 0 360; L 11.5 10.5 19.5 2.5; L 16.5 5.5 19 8; L 14 8 16 10 }
    'wifi'   { ARC 3 6 18 13 210 120; ARC 6 9.5 12 11 210 120; ARC 9 13 6 8 210 120; Dot ($x+11*$u) ($y+18*$u) (2*$u) $c }
    'bolt'   { Poly 'bolt' $x $y $s $c $true 1 }
    'net'    { StrokeRR ($x+3*$u) ($y+5*$u) (18*$u) (14*$u) (3*$u) $c $pw; L 3 10 21 10; L 7 15 11 15 }
    'globe'  { ARC 3 3 18 18 0 360; L 3 12 21 12; Arc ($x+8*$u) ($y+3*$u) (8*$u) (18*$u) 0 360 $c $pw }
    'info'   { ARC 3 3 18 18 0 360; L 12 11 12 16.5; Dot ($x+11.2*$u) ($y+7.5*$u) (1.8*$u) $c }
    'save'   { StrokeRR ($x+4*$u) ($y+4*$u) (16*$u) (16*$u) (2*$u) $c $pw; L 8 4 8 9.5; L 8 9.5 15 9.5; L 15 9.5 15 4.5; L 8 15 8 20; L 8 20 16 20; L 16 20 16 15; L 16 15 8 15 }
    'del'    { L 4 7 20 7; L 9.5 7 9.5 4; L 9.5 4 14.5 4; L 14.5 4 14.5 7; L 7 7 8 20; L 8 20 16 20; L 16 20 17 7 }
    'msg'    { StrokeRR ($x+3*$u) ($y+4*$u) (18*$u) (14*$u) (7*$u) $c $pw; L 6 18 5 20.5; L 5 20.5 9 18 }
    'cam'    { StrokeRR ($x+3*$u) ($y+6*$u) (18*$u) (13*$u) (3*$u) $c $pw; ARC 8.6 10 6.8 6.8 0 360; L 9 6 10.5 4; L 10.5 4 13.5 4; L 13.5 4 15 6 }
  }
}

# ---------- shared screen pieces ----------
$SX = 46   # screen x on canvas (phone 35 + frame 11)
$SCW = 308 # screen width

function PhoneFrame([float]$screenH){
  FillRR 35 10 330 ($screenH+22) 48 $frameC
  FillRR $SX 21 $SCW $screenH 38 $bg
}
function Notch{
  FillRR ($SX+$SCW/2-43) 30 86 22 11 $frameC
}
function StatusBar{
  Txt '20:49' (F 'Segoe UI' 11 'Bold') $txt ($SX+20) 32 60 'Near' 'Center'
  for($i=0;$i -lt 4;$i++){ $hh = 4+$i*2; FillRR ($SX+$SCW-96+$i*5) (46-$hh) 2.5 $hh 1 $txt }
  FillRR ($SX+$SCW-70) 39 19 9.5 3 (CA $txt 235)
  FillRR ($SX+$SCW-68.5) 40.5 12 6.5 1.5 $bg
}
function BNav([string]$active){
  $y = $script:bnavY
  FillRR $SX $y $SCW 62 0 $surf
  $items = @(
    @('home','Home','home'),('fixtures','Fixtures','cal'),('table','Table','cup'),('club','My Club','star'),('settings','Settings','gear')
  )
  for($i=0;$i -lt 5;$i++){
    $cx = $SX + $SCW/5*$i + $SCW/10
    $on = ($items[$i][0] -eq $active)
    $col = if($on){$accent}else{$muted}
    if($on){ FillRR ($cx-23) ($y+8) 46 26 13 (CA $accent 42) }
    Icon $items[$i][2] ($cx-9) ($y+12) 18 $col 1.9
    Txt $items[$i][1] $f08 $col ($cx-30) ($y+36) 60 'Center' 'Near'
  }
}
function Sec([string]$t,[float]$x,[float]$y,[string]$more,[float]$w){
  Txt $t.ToUpper() $f095b $muted $x ($y+2) ($w-56) 'Near' 'Near'
  if($more){ Txt $more $f095b $accent ($x+$w-60) ($y+2) 60 'Far' 'Near' }
  return ($y + 21)
}
function Caption([string]$t,[float]$y){
  $f1 = F 'Consolas' 9.5 'Bold'; $f2 = F 'Consolas' 9 'Regular'
  $s2 = '· QUIET MODERN · WIB'
  $w1 = $script:g.MeasureString($t,$f1).Width
  $w2 = $script:g.MeasureString($s2,$f2).Width
  $x0 = [float](200 - ($w1+$w2+8)/2)
  Txt $t  $f1 $ink     $x0        $y      ([float]$w1) 'Near' 'Near'
  Txt $s2 $f2 $inksoft ([float]($x0+$w1+8)) ([float]($y+0.5)) ([float]$w2) 'Near' 'Near'
}
function Wallpaper([float]$sh){
  $p = RRPath $SX 21 $SCW $sh 38
  $script:g.SetClip($p); $p.Dispose()
  FillRR $SX 21 $SCW $sh 38 (C 0x0B 0x1B 0x28)
  Glow ($SX+$SCW*0.82) 60 300 (C 0x1E 0x4A 0x5F) 110
  Glow ($SX+$SCW*0.12) (21+$sh) 320 (C 0x0E 0x2C 0x1E) 110
  $script:g.ResetClip()
}
function Glow([float]$cx,[float]$cy,[float]$rad,$c,[int]$amax){
  if($script:dry){ return }
  for($i=5;$i -ge 0;$i--){
    $al = [int]($amax*($i+1)/6*0.55)
    $b = New-Object System.Drawing.SolidBrush (CA $c $al)
    $rr = $rad*(1.0-0.14*$i)
    $script:g.FillEllipse($b,($cx-$rr),($cy-$rr),($rr*2),($rr*2))
    $b.Dispose()
  }
}
function Note([string[]]$ls,[float]$x,[float]$y,[float]$w){
  for($i=0;$i -lt $ls.Count;$i++){ Txt $ls[$i] $f095 $muted $x ($y+$i*13) $w 'Near' 'Near' }
  return ($y + $ls.Count*13 + 4)
}

function MatchRow([float]$x,[float]$y,[float]$w,[string]$h,[string]$hid,[string]$a,[string]$aid,[string]$mid,[bool]$isLive,[string]$meta,[bool]$fav){
  $rowH = 62
  $bgC = if($fav){ (Lerp $surf $accent 0.10) } else { $surf }
  FillRR $x $y $w $rowH 16 $bgC
  $pad = 11
  $cx = $x + $w/2
  $midCol = if($isLive){$live}else{$txt}
  Txt $mid $f13b $midCol ($cx-34) ($y+8) 68 'Center' 'Near'
  Crest $hid ($cx-34-8-20) ($y+9) 20
  Crest $aid ($cx+34+8) ($y+9) 20
  $favH = ($hid -eq 'chelsea'); $favA = ($aid -eq 'chelsea')
  $hCol = if($favH){$accent}else{$txt}; $aCol = if($favA){$accent}else{$txt}
  $hFont = if($favH){$f11b}else{$f11}
  $aFont = if($favA){$f11b}else{$f11}
  Txt $h $hFont $hCol ($x+$pad) ($y+12) 64 'Far' 'Near'
  Txt $a $aFont $aCol ($cx+34+18+8+6) ($y+12) 64 'Near' 'Near'
  $dotC = switch -regex ($meta) { '^LIVE' { $live } '^Scheduled' { $accent } '^Full Time' { $muted } default { $warn } }
  Dot ($x+$pad) ($y+42) 7 $dotC
  Txt $meta $f09 $muted ($x+$pad+13) ($y+36) ($w-$pad*2-13) 'Near' 'Near'
  return ($y + $rowH + 7)
}
function HeroCard([float]$x,[float]$y,[float]$w){
  $h = 208
  FillRR $x $y $w $h 24 $high
  $p = 15
  Txt 'NEXT MATCH — CHELSEA' $f09b $accent ($x+$p) ($y+12) ($w-2*$p) 'Near' 'Near'
  $cyc = $y+40
  Crest 'chelsea' ($x+$w*0.25-23) $cyc 46
  Crest 'arsenal' ($x+$w*0.75-23) $cyc 46
  Txt 'Chelsea' $f11b $accent ($x+10) ($cyc+50) ($w/2-10) 'Center' 'Near'
  Txt 'Arsenal' $f11 $txt ($x+$w/2) ($cyc+50) ($w/2-10) 'Center' 'Near'
  Txt 'HOME' $f08b $muted ($x+10) ($cyc+68) ($w/2-10) 'Center' 'Near'
  Txt 'AWAY' $f08b $muted ($x+$w/2) ($cyc+68) ($w/2-10) 'Center' 'Near'
  Txt 'vs' $f11 $muted ($x+$w/2-20) ($cyc+16) 40 'Center' 'Near'
  Txt 'Sun 28 Dec · 21:00 WIB' $f115 $txt ($x+$p) ($y+118) ($w-2*$p) 'Near' 'Near'
  $pillW = 150
  FillRR ($x+$p) ($y+140) $pillW 26 13 (Lerp $high $accent 0.14)
  Txt 'KICK-OFF IN' $f08b $muted ($x+$p+12) ($y+140) 62 'Near' 'Center'
  Txt '2d 04h 31m' $f11b $accent ($x+$p+62) ($y+140) ($pillW-70) 'Near' 'Center'
  Txt 'Venue: Stamford Bridge, London' $f095 $muted ($x+$p) ($y+176) ($w-2*$p) 'Near' 'Near'
  return ($y + $h)
}
function PositionCard([float]$x,[float]$y,[float]$w){
  $h = 96
  FillRR $x $y $w $h 16 $surf
  Txt '#4' $f30 $accent ($x+13) ($y+10) 70 'Near' 'Near'
  Crest 'chelsea' ($x+78) ($y+16) 26
  Txt 'Chelsea' $f12b $txt ($x+112) ($y+16) 120 'Near' 'Near'
  Txt 'of 20 · 36 pts' $f09 $muted ($x+112) ($y+34) 120 'Near' 'Near'
  Txt 'GD +12' $f12b $txt ($x+$w-90) ($y+16) 77 'Far' 'Near'
  Txt 'GF 34 · GA 22' $f09 $muted ($x+$w-110) ($y+35) 97 'Far' 'Near'
  Txt 'P 19   W 11   D 3   L 5' $f10 $muted ($x+13) ($y+58) ($w-26) 'Near' 'Near'
  Txt 'Champions League' $f095b $accent ($x+13) ($y+76) ($w-26) 'Near' 'Near'
  return ($y+$h)
}
function FStrip([float]$x,[float]$y,[float]$w,[string]$nm,[string]$rec,[string]$posB,[float]$posBSize,[string]$posS){
  FillRR $x $y $w 46 16 (Lerp $bg $accent 0.10)
  Crest 'chelsea' ($x+12) ($y+11) 24
  Txt $nm $f12b $accent ($x+44) ($y+7) 150 'Near' 'Near'
  Txt $rec $f09 $muted ($x+44) ($y+25) ($w-44-16) 'Near' 'Near'
  if($posS){
    Txt $posB (F 'Segoe UI' $posBSize 'Bold') $accent ($x+$w-110) ($y+6) 96 'Far' 'Near'
    Txt $posS $f09 $muted ($x+$w-110) ($y+26) 96 'Far' 'Near'
  } else {
    Txt $posB $f095b $accent ($x+$w-110) ($y+16) 96 'Far' 'Near'
  }
  return ($y+46)
}
# standings table
function THead([float]$x,[float]$y){
  $f = $f08
  Txt '#' $f $muted ($x+14) ($y+3) 13 'Center' 'Near'
  Txt 'CLUB' $f $muted ($x+52) ($y+3) 60 'Near' 'Near'
  Txt 'P'  $f $muted ($x+170) ($y+3) 14 'Center' 'Near'
  Txt 'W'  $f $muted ($x+188) ($y+3) 14 'Center' 'Near'
  Txt 'D'  $f $muted ($x+206) ($y+3) 14 'Center' 'Near'
  Txt 'L'  $f $muted ($x+224) ($y+3) 14 'Center' 'Near'
  Txt 'GD' $f $muted ($x+238) ($y+3) 24 'Center' 'Near'
  Txt 'PTS' $f $muted ($x+256) ($y+3) 24 'Center' 'Near'
  return ($y+14)
}
function TRow([float]$x,[float]$y,[string]$pos,[string]$id,[string]$nm,[string]$pp,[string]$ww,[string]$dd,[string]$ll,[string]$gd,[string]$pts,[string]$q,[bool]$hl){
  if($hl){ FillRR $x ($y-3) 280 30 10 (Lerp $bg $accent 0.16) }
  $qc = if($q -eq 'ucl'){$accent} elseif($q -eq 'europa'){$warn} elseif($q -eq 'releg'){$live} else {(CA $muted 40)}
  FillRR ($x+6) ($y+6) 3 14 1.5 $qc
  Txt $pos $f09 $muted ($x+14) ($y+7) 13 'Center' 'Near'
  Crest $id ($x+31) ($y+5) 16
  $nc = if($hl){$accent}else{$txt}; $nf = if($hl){$f095b}else{$f095}
  Txt $nm $nf $nc ($x+52) ($y+7) 112 'Near' 'Near'
  Txt $pp $f095 $muted ($x+170) ($y+7) 14 'Center' 'Near'
  Txt $ww $f095 $muted ($x+188) ($y+7) 14 'Center' 'Near'
  Txt $dd $f095 $muted ($x+206) ($y+7) 14 'Center' 'Near'
  Txt $ll $f095 $muted ($x+224) ($y+7) 14 'Center' 'Near'
  Txt $gd $f095 $muted ($x+238) ($y+7) 24 'Center' 'Near'
  $pf = if($hl){$f095b}else{$f095b}; $pc = if($hl){$accent}else{$txt}
  Txt $pts $pf $pc ($x+256) ($y+7) 24 'Center' 'Near'
  return ($y+28)
}
function TEllipsis([float]$x,[float]$y){
  Txt '···' $f10m $muted $x ($y+1) 280 'Center' 'Near'
  return ($y+16)
}
# settings/status pieces
function Card([float]$x,[float]$y,[float]$w,[float]$h){
  FillRR $x $y $w $h 16 $surf
}
function Field([float]$x,[float]$y,[float]$w){
  FillRR $x $y $w 46 12 (Lerp $surf $high 0.35)
  StrokeRR $x $y $w 46 12 $high 1
  Txt 'YOUR API-NINJAS KEY' $f085b $accent ($x+12) ($y+8) ($w-24) 'Near' 'Near'
  Txt 'Using build-time key from .env' $f11 $muted ($x+12) ($y+23) ($w-24) 'Near' 'Near'
  return ($y+46)
}
function SRow([float]$x,[float]$y,[float]$w,[string]$icon,[string]$t,[string]$d1,[string]$d2){
  $h = 22 + 12 + 6
  if($d2){ $h = 22 + 24 + 6 }
  Icon $icon ($x+13) ($y+9) 18 $accent 1.9
  Txt $t $f12 $txt ($x+43) ($y+7) ($w-56) 'Near' 'Near'
  Txt $d1 $f095 $muted ($x+43) ($y+24) ($w-56) 'Near' 'Near'
  if($d2){ Txt $d2 $f095 $muted ($x+43) ($y+37) ($w-56) 'Near' 'Near' }
  return ($y+$h)
}
function StRow([float]$x,[float]$y,[float]$w,[string]$icon,[string]$t,[string]$d){
  FillRR $x $y $w 52 16 $surf
  Icon $icon ($x+13) ($y+17) 18 $accent 1.9
  Txt $t $f12 $txt ($x+43) ($y+9) ($w-56) 'Near' 'Near'
  Txt $d $f095 $muted ($x+43) ($y+26) ($w-56) 'Near' 'Near'
  return ($y+60)
}
function DetRow([float]$x,[float]$y,[float]$w,[string]$ep){
  Icon 'ok' ($x+13) ($y+8) 16 $accent 1.9
  Txt $ep $f10mb $txt ($x+41) ($y+3) ($w-54) 'Near' 'Near'
  Txt 'HTTP 200' $f09 $muted ($x+41) ($y+18) ($w-54) 'Near' 'Near'
  return ($y+34)
}
# widget pieces
function WHead([float]$x,[float]$y,[float]$w,[bool]$pos){
  Txt 'EPL MATCH CENTER' $f09b $accent ($x+13) ($y+11) 112 'Near' 'Near'
  if($pos){ Txt 'CHE #4 · 36' $f085b $accent ($x+120) ($y+11) ($w-120-84) 'Far' 'Near' }
  $px = if($pos){ $x+$w-71 } else { $x+$w-64 }
  FillRR $px ($y+8) 40 15 7 $livebg
  Dot ($px+7) ($y+13) 5 $live
  Txt 'LIVE' $f08b $live ($px+15) ($y+8.5) 24 'Near' 'Near'
  Icon 'refresh' ($x+$w-26) ($y+10) 12 $muted 1.8
}
function WSub([float]$x,[float]$y){
  Txt 'Updated 20:45' $f085 $muted ($x+13) $y 120 'Near' 'Near'
}
function WNext([float]$x,[float]$y,[float]$w,[string]$right,[bool]$accentRight){
  Crest 'chelsea' ($x+13) ($y+2) 20
  Txt 'H · CHE vs ARS' $f11b $txt ($x+41) ($y+5) ($w-41-100) 'Near' 'Near'
  $f = if($accentRight){$f095b}else{$f095}; $c = if($accentRight){$accent}else{$muted}
  Txt $right $f $c ($x+$w-13-98) ($y+6) 98 'Far' 'Near'
}
function WLine([float]$x,[float]$y,[float]$w,[string]$lc,[string]$lid,[string]$mid,[bool]$midLive,[string]$rc,[string]$rid,[bool]$lfav,[bool]$rfav){
  $abW = ($w-118)/2
  $fl = if($lfav){$f095b}else{$f095}; $cl = if($lfav){$accent}else{$txt}
  $fr = if($rfav){$f095b}else{$f095}; $cr = if($rfav){$accent}else{$txt}
  $mc = if($midLive){$live}else{$muted}; $mf = if($midLive){$f095b}else{$f095}
  Txt $lc $fl $cl ($x+13) ($y+1) $abW 'Far' 'Near'
  Crest $lid ($x+13+$abW+5) ($y) 13
  Txt $mid $mf $mc ($x+13+$abW+23) ($y+0.5) 46 'Center' 'Near'
  Crest $rid ($x+13+$abW+74) ($y) 13
  Txt $rc $fr $cr ($x+13+$abW+92) ($y+1) $abW 'Near' 'Near'
}
function HsIcons([float]$y){
  $ic = @('cup','star','bolt','net')
  for($i=0;$i -lt 4;$i++){
    $cell = ($SCW-32)/4
    $ix = $SX + 16 + $cell*$i + ($cell-42)/2
    FillRR $ix $y 42 42 13 (CA $white 33)
    Icon $ic[$i] ($ix+11) ($y+11) 20 $white 1.8
  }
}
function HsDock([float]$y){
  FillRR ($SX+16) $y ($SCW-32) 44 22 (CA $white 36)
  $ic = @('play','msg','cam','cal')
  for($i=0;$i -lt 4;$i++){
    $cell = ($SCW-32)/4
    $ix = $SX + 16 + $cell*$i + ($cell-20)/2
    Icon $ic[$i] $ix ($y+12) 20 $white 1.8
  }
}

# ---------- two-pass runner ----------
function RunScreen([string]$name,[string]$cap,[scriptblock]$sb,[bool]$wall){
  $script:dry = $true
  $bottom = & $sb
  $script:dry = $false
  $sh = [float]($bottom - 21)
  Canvas 400 ([int]($bottom + 22 + 12 + 40))
  PhoneFrame $sh
  if($wall){ Wallpaper $sh } else { Notch; StatusBar }
  & $sb | Out-Null
  Caption $cap ([float](10 + $sh + 22 + 15))
  SavePng ($name + '.png')
}

# ============================================================
# SCREEN: dashboard
# ============================================================
$sbDashboard = {
  $x = $SX+14; $w = 280; $y = 46
  Txt 'Match Center' $f135 $txt $x ($y+2) 180 'Near' 'Near'
  Txt 'Updated 4 min ago' $f10 $muted $x ($y+27) 180 'Near' 'Near'
  Icon 'refresh' ($SX+$SCW-44) ($y+6) 16 $muted 2
  $y += 56
  $y = HeroCard $x $y $w
  $y += 18
  $y = Sec 'Live now' $x $y '' $w
  $y = MatchRow $x $y $w 'Liverpool' 'liverpool' 'Man City' 'manchester_city' '2 – 1' $true "LIVE · 67' · Anfield" $false
  $y = MatchRow $x $y $w 'Tottenham' 'tottenham_hotspur' 'Aston Villa' 'aston_villa' 'LIVE*' $true 'LIVE · Villa Park' $false
  $y += 8
  $y = Sec "Today's fixtures" $x $y 'See all' $w
  $y = MatchRow $x $y $w 'Chelsea' 'chelsea' 'Arsenal' 'arsenal' '21:00' $false 'Scheduled · Stamford Bridge' $true
  $y = MatchRow $x $y $w 'Everton' 'everton' 'Fulham' 'fulham' '23:15' $false 'Scheduled · Goodison Park' $false
  $y += 8
  $y = Sec 'League position' $x $y 'Full table' $w
  $y = PositionCard $x $y $w
  $navY = $y + 12
  $script:bnavY = $navY
  BNav 'home'
  return ($navY + 62)
}

# ============================================================
# SCREEN: fixtures
# ============================================================
$sbFixtures = {
  $x = $SX+14; $w = 280; $y = 46
  Txt 'Fixtures' $f135 $txt $x ($y+2) 180 'Near' 'Near'
  Txt 'Sunday, 28 Dec 2026' $f10 $muted $x ($y+27) 180 'Near' 'Near'
  Icon 'refresh' ($SX+$SCW-44) ($y+6) 16 $muted 2
  $y += 56
  $y = Sec 'In play' $x $y '' $w
  $y = MatchRow $x $y $w 'Liverpool' 'liverpool' 'Man City' 'manchester_city' '2 – 1' $true "LIVE · 67' · Anfield" $false
  $y = MatchRow $x $y $w 'Tottenham' 'tottenham_hotspur' 'Aston Villa' 'aston_villa' 'LIVE*' $true 'LIVE · Villa Park' $false
  $y += 8
  $y = Sec 'All fixtures today' $x $y '' $w
  $y = MatchRow $x $y $w 'Chelsea' 'chelsea' 'Arsenal' 'arsenal' '21:00' $false 'Scheduled · Stamford Bridge' $true
  $y = MatchRow $x $y $w 'Everton' 'everton' 'Fulham' 'fulham' '23:15' $false 'Scheduled · Goodison Park' $false
  $y = MatchRow $x $y $w 'West Ham' 'west_ham_united' 'Man United' 'manchester_united' '18:30' $false 'Scheduled · London Stadium' $false
  $y = MatchRow $x $y $w 'Sunderland' 'sunderland' 'Crystal Palace' 'crystal_palace' '22:00' $false 'Scheduled · Stadium of Light' $false
  $y = MatchRow $x $y $w 'Bournemouth' 'bournemouth' 'Newcastle' 'newcastle_united' '01:30' $false 'Scheduled · Vitality Stadium' $false
  $y = MatchRow $x $y $w 'Brighton' 'brighton' 'Nottingham Forest' 'nottingham_forest' '04:00' $false 'Scheduled · Amex Stadium' $false
  $y = Note @('Last updated 20:45. Kick-off times in WIB.') $x ($y+4) $w
  $navY = $y + 10
  $script:bnavY = $navY
  BNav 'fixtures'
  return ($navY + 62)
}

# ============================================================
# SCREEN: standings
# ============================================================
$sbStandings = {
  $x = $SX+14; $w = 280; $y = 46
  Txt 'Premier League Table' $f135 $txt $x ($y+2) 220 'Near' 'Near'
  Txt 'Season 2026-27 · 20 clubs' $f10 $muted $x ($y+27) 220 'Near' 'Near'
  Icon 'refresh' ($SX+$SCW-44) ($y+6) 16 $muted 2
  $y += 56
  $y = FStrip $x $y $w 'Chelsea' '19 played · W11 D3 L5' '#4' 14 '36 pts · GD +12'
  $y += 12
  $y = Sec 'Full table' $x $y '' $w
  $y = THead $x $y
  $y = TRow $x $y '1' 'arsenal' 'Arsenal' '19' '14' '1' '4' '+24' '44' 'ucl' $false
  $y = TRow $x $y '2' 'manchester_city' 'Man City' '19' '13' '2' '4' '+21' '42' 'ucl' $false
  $y = TRow $x $y '3' 'liverpool' 'Liverpool' '19' '12' '3' '4' '+18' '41' 'ucl' $false
  $y = TRow $x $y '4' 'chelsea' 'Chelsea' '19' '11' '4' '4' '+12' '36' 'ucl' $true
  $y = TRow $x $y '5' 'tottenham_hotspur' 'Tottenham' '19' '10' '3' '6' '+9' '33' 'europa' $false
  $y = TRow $x $y '6' 'newcastle_united' 'Newcastle' '19' '9' '4' '6' '+7' '31' '' $false
  $y = TRow $x $y '7' 'aston_villa' 'Aston Villa' '19' '8' '5' '6' '+5' '30' '' $false
  $y = TRow $x $y '8' 'brighton' 'Brighton' '19' '8' '5' '6' '+4' '28' '' $false
  $y = TEllipsis $x $y
  $y = TRow $x $y '18' 'leeds_united' 'Leeds' '19' '4' '3' '12' '-18' '15' 'releg' $false
  $y = TRow $x $y '19' 'wolverhampton_wanderers' 'Wolves' '19' '3' '2' '14' '-22' '12' 'releg' $false
  $y = TRow $x $y '20' 'coventry' 'Coventry' '19' '2' '1' '16' '-26' '10' 'releg' $false
  $y = Note @('Last updated 20:45.','Positions update shortly after each match ends.') $x ($y+6) $w
  $navY = $y + 10
  $script:bnavY = $navY
  BNav 'table'
  return ($navY + 62)
}

# ============================================================
# SCREEN: myclub
# ============================================================
$sbMyClub = {
  $x = $SX+14; $w = 280; $y = 46
  Txt 'My Club' $f135 $txt $x ($y+2) 180 'Near' 'Near'
  Txt 'Fixtures, countdown and table focus' $f10 $muted $x ($y+27) 200 'Near' 'Near'
  Txt 'follow your club.' $f10 $muted $x ($y+40) 200 'Near' 'Near'
  Icon 'refresh' ($SX+$SCW-44) ($y+6) 16 $muted 2
  $y += 68
  $y = FStrip $x $y $w 'Chelsea' 'Next: CHE vs ARS · Sun 28 Dec · 21:00' 'YOUR CLUB' 0 ''
  $y += 2
  $y = Sec 'Upcoming fixtures' $x $y '' $w
  $y = MatchRow $x $y $w 'Chelsea' 'chelsea' 'Arsenal' 'arsenal' '21:00' $false 'Scheduled · Stamford Bridge' $true
  $y = MatchRow $x $y $w 'Wolves' 'wolverhampton_wanderers' 'Chelsea' 'chelsea' '23:15' $false 'Scheduled · Molineux' $true
  $y = MatchRow $x $y $w 'Chelsea' 'chelsea' 'Newcastle' 'newcastle_united' '21:00' $false 'Scheduled · Stamford Bridge' $true
  $y = MatchRow $x $y $w 'Chelsea' 'chelsea' 'Bournemouth' 'bournemouth' '22:00' $false 'Scheduled · Stamford Bridge' $true
  $y = MatchRow $x $y $w 'Aston Villa' 'aston_villa' 'Chelsea' 'chelsea' '20:30' $false 'Scheduled · Villa Park' $true
  $y += 8
  $y = Sec 'Recent results' $x $y '' $w
  $y = MatchRow $x $y $w 'Fulham' 'fulham' 'Chelsea' 'chelsea' '2 – 3' $false 'Full Time · Craven Cottage' $true
  $y = MatchRow $x $y $w 'Chelsea' 'chelsea' 'Brighton' 'brighton' '4 – 3' $false 'Full Time · Stamford Bridge' $true
  $y = MatchRow $x $y $w 'Sunderland' 'sunderland' 'Chelsea' 'chelsea' '0 – 2' $false 'Full Time · Stadium of Light' $true
  $y = MatchRow $x $y $w 'Man City' 'manchester_city' 'Chelsea' 'chelsea' '1 – 1' $false 'Full Time · Etihad Stadium' $true
  $y = Note @('Changing your club refreshes fixtures,','countdown and standings highlights for that team.') $x ($y+4) $w
  $navY = $y + 10
  $script:bnavY = $navY
  BNav 'club'
  return ($navY + 62)
}

# ============================================================
# SCREEN: settings
# ============================================================
$sbSettings = {
  $x = $SX+14; $w = 280; $y = 46
  Txt 'Settings' $f135 $txt $x ($y+2) 180 'Near' 'Near'
  $y += 46
  $y = Sec 'API key (API-Ninjas)' $x $y '' $w
  Card $x $y $w 122
  $ry = $y + 12
  $ry = Field $x $ry $w
  $ry += 8
  Icon 'save' ($x+12) ($ry+2) 13 $accent 2
  Txt 'Save' $f105 $accent ($x+29) $ry 60 'Near' 'Near'
  Icon 'del' ($x+82) ($ry+2) 13 $accent 2
  Txt 'Use .env key' $f105 $accent ($x+99) $ry 90 'Near' 'Near'
  $ry += 24
  $ry = Note @('Using the key injected from the project .env file.') $x $ry $w
  $y += 122
  $y += 10
  $y = Sec 'Data & sync' $x $y '' $w
  Card $x $y $w 120
  $ry = $y + 14
  $ry = SRow $x $ry $w 'bolt' 'Refresh now' 'Fetch fixtures, favorite club matches' 'and standings.'
  Line ($x+12) ($ry+2) ($x+$w-12) ($ry+2) (CA $high 140) 1
  $ry += 6
  $ry = SRow $x $ry $w 'net' 'API connection status' 'Endpoint results, key state and errors.' ''
  $y += 120
  $y += 10
  $y = Sec 'About' $x $y '' $w
  Card $x $y $w 174
  $ry = $y + 14
  $ry = SRow $x $ry $w 'globe' 'Timezone' 'All times are shown in' 'Asia/Jakarta (WIB, UTC+7).'
  Line ($x+12) ($ry+2) ($x+$w-12) ($ry+2) (CA $high 140) 1
  $ry += 6
  $ry = SRow $x $ry $w 'info' 'Background refresh' 'Refreshes at least every 15 minutes. Android' 'may defer background work to save battery.'
  Line ($x+12) ($ry+2) ($x+$w-12) ($ry+2) (CA $high 140) 1
  $ry += 6
  $ry = SRow $x $ry $w 'info' 'Version' 'EPL Match Center 1.0.0' ''
  $y += 174
  $navY = $y + 12
  $script:bnavY = $navY
  BNav 'settings'
  return ($navY + 62)
}

# ============================================================
# SCREEN: status (no bottom nav)
# ============================================================
$sbStatus = {
  $x = $SX+14; $w = 280; $y = 46
  Icon 'back' ($SX+14) 40 18 $muted 2
  Txt 'API Status' $f17 $txt ($SX+42) 40 200 'Near' 'Near'
  $y = 92
  $y = StRow $x $y $w 'key' 'API key' 'Configured (…9f2c1a).'
  $y = StRow $x $y $w 'wifi' 'Network' 'Connected.'
  $y = StRow $x $y $w 'refresh' 'Last successful update' 'Today 20:45 WIB.'
  $y += 12
  $y = Sec 'Last refresh detail' $x $y '' $w
  Card $x $y $w 147
  $ry = $y + 12
  $ry = DetRow $x $ry $w 'soccermatches?date=…'
  $ry = DetRow $x $ry $w 'soccermatches?team=…'
  $ry = DetRow $x $ry $w 'soccerstandings'
  $ry = Note @('Attempted at 20:45.') $x $ry $w
  $y += 147
  $y = Note @('The free API plan hides in-play scores. During live matches the app shows','statuses only and never displays invented scores; final scores appear','when matches end.') $x ($y+12) $w
  return ($y + 24)
}

# ============================================================
# SCREEN: widget 4x2 (homescreen)
# ============================================================
$sbWidget42 = {
  $SH = 600
  $x = $SX+16; $tw = $SCW-32
  Txt '20:49' $f47l $white $x 58 220 'Near' 'Near'
  Txt 'Sun, Dec 28' $f11 (CA $white 190) ($x+2) 122 200 'Near' 'Near'
  $ty = 170
  FillRR $x $ty $tw 198 18 $surf
  WHead $x $ty $tw $true
  WSub $x ($ty+26)
  WNext $x ($ty+44) $tw 'In 2d 04h 31m' $true
  $ly = $ty + 70
  WLine $x $ly       $tw 'CHE' 'chelsea' '21:00' $false 'ARS' 'arsenal' $true $false
  WLine $x ($ly+22)  $tw 'LIV' 'liverpool' '2 – 1' $true 'MCI' 'manchester_city' $false $false
  WLine $x ($ly+44)  $tw 'TOT' 'tottenham_hotspur' 'LIVE' $true 'AVL' 'aston_villa' $false $false
  WLine $x ($ly+66)  $tw 'EVE' 'everton' '23:15' $false 'FUL' 'fulham' $false $false
  Txt '+2 more — resize the widget taller' $f085 $muted ($x+13) ($ty+178) 200 'Near' 'Near'
  HsIcons 436
  HsDock 520
  return $SH
}

# ============================================================
# SCREEN: widget 4x4 (homescreen)
# ============================================================
$sbWidget44 = {
  $SH = 660
  $x = $SX+16; $tw = $SCW-32
  Txt '20:49' $f34l $white $x 56 220 'Near' 'Near'
  Txt 'Sun, Dec 28' $f11 (CA $white 190) ($x+2) 100 200 'Near' 'Near'
  $ty = 136
  FillRR $x $ty $tw 252 18 $surf
  WHead $x $ty $tw $false
  WSub $x ($ty+26)
  WNext $x ($ty+44) $tw 'Sun 28 Dec · 21:00' $false
  Txt 'In 2d 04h 31m' $f095b $accent ($x+13) ($ty+72) 140 'Near' 'Near'
  Txt 'CHE #4 · 36 pts' $f09b $accent ($x+13+120) ($ty+73) ($tw-13-120-13) 'Far' 'Near'
  Txt 'TODAY (WIB)' $f085b $accent ($x+13) ($ty+92) 140 'Near' 'Near'
  $ly = $ty + 108
  WLine $x $ly       $tw 'CHE' 'chelsea' '21:00' $false 'ARS' 'arsenal' $true $false
  WLine $x ($ly+22)  $tw 'LIV' 'liverpool' '2 – 1' $true 'MCI' 'manchester_city' $false $false
  WLine $x ($ly+44)  $tw 'TOT' 'tottenham_hotspur' 'LIVE' $true 'AVL' 'aston_villa' $false $false
  WLine $x ($ly+66)  $tw 'EVE' 'everton' '23:15' $false 'FUL' 'fulham' $false $false
  WLine $x ($ly+88)  $tw 'BOU' 'bournemouth' '01:30' $false 'NEW' 'newcastle_united' $false $false
  WLine $x ($ly+110) $tw 'BHA' 'brighton' '04:00' $false 'NFO' 'nottingham_forest' $false $false
  HsIcons 500
  HsDock 580
  return $SH
}

# ============================================================
# RUN ALL
# ============================================================
RunScreen 'dashboard'  'DASHBOARD'                        $sbDashboard  $false
RunScreen 'fixtures'   'FIXTURES'                         $sbFixtures   $false
RunScreen 'standings'  'STANDINGS'                        $sbStandings  $false
RunScreen 'myclub'     'MY CLUB — UPCOMING & RESULTS'     $sbMyClub     $false
RunScreen 'settings'   'SETTINGS'                         $sbSettings   $false
RunScreen 'status'     'API STATUS'                       $sbStatus     $false
RunScreen 'widget-4x2' 'WIDGET · 4×2 — NEXT MATCH + TODAY' $sbWidget42  $true
RunScreen 'widget-4x4' 'WIDGET · 4×4 — FULL DAY'          $sbWidget44   $true
Write-Output 'done.'
