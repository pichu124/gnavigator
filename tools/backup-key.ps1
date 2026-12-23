# Cất khoá ký app Android vào GitHub Secrets và giữ một bản sao trên máy này.
# Chạy trong thư mục repo:  powershell -ExecutionPolicy Bypass -File tools\backup-key.ps1
param(
    [string]$SaveTo = $(if (Test-Path 'D:\garmin') { 'D:\garmin' } else { [Environment]::GetFolderPath('MyDocuments') }),
    [string]$Downloads = ''
)
$ErrorActionPreference = 'Stop'
$repo = 'https://github.com/pichu124/gnavigator'
$newSecret = "$repo/settings/secrets/actions/new"
$artifact = 'khoa-ky-da-ma-hoa'

if (-not $Downloads) { $Downloads = (New-Object -ComObject Shell.Application).NameSpace('shell:Downloads').Self.Path }
$started = Get-Date

$key = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($key)
$hex = -join ($key | ForEach-Object { $_.ToString('x2') })

Write-Host ''
Write-Host 'BƯỚC 1/4: tạo secret KEY_TRANSFER' -ForegroundColor Cyan
Write-Host 'Trang GitHub sắp mở. Ô Name gõ:  KEY_TRANSFER'
Write-Host 'Ô Secret: bấm Ctrl+V (mật mã đã nằm sẵn trong bộ nhớ dán), rồi bấm Add secret.'
Write-Host 'Nếu báo đã có KEY_TRANSFER từ lần trước thì xoá cái cũ rồi thêm lại.'
Set-Clipboard -Value $hex
Start-Process $newSecret
Read-Host 'Thêm xong thì bấm Enter' | Out-Null

Write-Host ''
Write-Host 'BƯỚC 2/4: chạy backup-key trên GitHub' -ForegroundColor Cyan
Write-Host 'Trên trang sắp mở: bấm Run workflow, rồi bấm nút Run workflow màu xanh.'
Write-Host 'Đợi khoảng 1 phút tới khi có dấu tích xanh, bấm vào dòng backup-key đó,'
Write-Host "kéo xuống mục Artifacts và bấm $artifact để tải về."
Start-Process "$repo/actions/workflows/backup-key.yml"
Write-Host "Đang chờ tệp trong $Downloads (bấm Ctrl+C nếu muốn dừng)..."
$zip = $null
while (-not $zip) {
    Start-Sleep -Seconds 1
    $zip = Get-ChildItem -Path $Downloads -Filter "$artifact*.zip" | Where-Object { $_.LastWriteTime -gt $started } |
        Sort-Object LastWriteTime | Select-Object -Last 1
}
Start-Sleep -Seconds 1

Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($zip.FullName)
function Read-Entry([string]$name) {
    $stream = $archive.GetEntry($name).Open()
    $memory = New-Object IO.MemoryStream
    $stream.CopyTo($memory)
    $stream.Dispose()
    return , $memory.ToArray()
}
try {
    $iv = [Text.Encoding]::ASCII.GetString((Read-Entry 'iv.txt')).Trim()
    $expected = [Text.Encoding]::ASCII.GetString((Read-Entry 'sha256.txt')).Trim()
    $data = Read-Entry 'key.enc'
} finally { $archive.Dispose() }

$aes = [Security.Cryptography.Aes]::Create()
$aes.Key = $key
$aes.IV = [byte[]](0..15 | ForEach-Object { [Convert]::ToByte($iv.Substring($_ * 2, 2), 16) })
$sum = ''
try {
    $plain = $aes.CreateDecryptor().TransformFinalBlock($data, 0, $data.Length)
    $sum = -join ([Security.Cryptography.SHA256]::Create().ComputeHash($plain) | ForEach-Object { $_.ToString('x2') })
} catch { }
if ($sum -ne $expected) { throw 'Không giải mã được khoá. Xoá KEY_TRANSFER trên GitHub rồi chạy lại từ đầu.' }

$file = Join-Path $SaveTo 'gnavigator-android.keystore'
if ((Test-Path $file) -and ((Get-FileHash $file -Algorithm SHA256).Hash -ne $sum)) {
    throw "$file đã có và khác khoá vừa tải. Đổi tên tệp cũ rồi chạy lại."
}
[IO.File]::WriteAllBytes($file, $plain)
Write-Host ''
Write-Host "Đã lưu bản sao khoá: $file" -ForegroundColor Green

Write-Host ''
Write-Host 'BƯỚC 3/4: tạo secret ANDROID_KEYSTORE_B64' -ForegroundColor Cyan
Write-Host 'Trên trang sắp mở, ô Name gõ:  ANDROID_KEYSTORE_B64'
Write-Host 'Ô Secret: bấm Ctrl+V, rồi bấm Add secret.'
Set-Clipboard -Value ([Convert]::ToBase64String($plain))
Start-Process $newSecret
Read-Host 'Thêm xong thì bấm Enter' | Out-Null
Set-Clipboard -Value ' '

Write-Host ''
Write-Host 'BƯỚC 4/4: xoá secret KEY_TRANSFER' -ForegroundColor Cyan
Write-Host 'Trên trang sắp mở, bấm hình thùng rác ở dòng KEY_TRANSFER. Giữ lại ANDROID_KEYSTORE_B64.'
Start-Process "$repo/settings/secrets/actions"
Write-Host ''
Write-Host "XONG. Chép thêm $file sang USB hoặc ổ khác, cùng với developer_key của Garmin." -ForegroundColor Green
Write-Host 'Đừng gửi tệp này cho ai và đừng bỏ vào thư mục repo.'
