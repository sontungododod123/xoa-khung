# Phát hành bản mới: tăng phiên bản, chạy test, build APK đã ký, đẩy mã nguồn và APK lên GitHub.
# Ứng dụng trên máy người dùng đọc version.json trong bản phát hành mới nhất rồi tự cập nhật.
#
#   .\release.ps1 -Notes "Sửa lỗi nhận khung trên ảnh tối"
#   .\release.ps1 -Notes "..." -Version 1.1.0     # tự đặt số phiên bản
#   .\release.ps1 -Notes "..." -iPhone            # chỉ iPhone có bản mới, máy Android không bị bắt cập nhật
param(
    [Parameter(Mandatory)][string]$Notes,
    [ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version,
    [switch]$iPhone
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$utf8 = New-Object Text.UTF8Encoding $false
[Console]::OutputEncoding = $utf8
$gh = (Get-Command gh -ErrorAction SilentlyContinue).Source
if (-not $gh) { $gh = 'C:\Program Files\GitHub CLI\gh.exe' }

function Invoke-Step([string]$What, [scriptblock]$Command) {
    Write-Host "== $What"
    & $Command
    if ($LASTEXITCODE -ne 0) { throw "$What thất bại (mã $LASTEXITCODE)" }
}

if (-not (Test-Path 'signing/release.jks')) { throw 'Thiếu signing/release.jks. APK ký bằng khóa khác sẽ không cập nhật đè lên bản cũ được.' }
$repo = ((Get-Content gradle.properties) -match '^github\.repo=')[0].Split('=')[1].Trim()
Invoke-Step 'Kiểm tra đăng nhập GitHub' { & $gh auth status --hostname github.com }

# Bản đã có tag trên GitHub thì tăng số; chưa có (lần đầu, hoặc lần trước lỗi giữa chừng) thì dùng lại số cũ.
$current = @{}
Get-Content version.properties | Where-Object { $_ -match '=' } | ForEach-Object { $k, $v = $_.Split('='); $current[$k.Trim()] = $v.Trim() }
$code = [int]$current.code
$name = $current.name
$released = git ls-remote --tags origin "refs/tags/v$name"
if ($LASTEXITCODE -ne 0) { throw 'Không đọc được kho GitHub' }
if ($released) {
    $code++
    $p = $name.Split('.')
    $name = if ($Version) { $Version } else { "$($p[0]).$($p[1]).$([int]$p[2] + 1)" }
} elseif ($Version) { $name = $Version }
[IO.File]::WriteAllText("$PSScriptRoot\version.properties", "code=$code`nname=$name`n", $utf8)
Write-Host "== Phiên bản $name (mã $code)"

$build = Join-Path ([IO.Path]::GetTempPath()) "xoakhung-release-$code"
$dir = Get-Content local.properties -ErrorAction SilentlyContinue | Where-Object { $_ -like 'build.dir=*' } | Select-Object -First 1
$out = if ($dir) { $dir.Substring(10).Trim() + '/app' } else { 'app/build' }
New-Item -ItemType Directory -Force $build | Out-Null
if ($iPhone) {
    # App Android đọc version.json của bản mới nhất, nên bản này mang theo nguyên thông tin và APK Android đang phát hành.
    Remove-Item "$build\*.apk" -ErrorAction SilentlyContinue
    Invoke-Step 'Lấy bản Android đang phát hành' { & $gh release download --repo $repo --pattern version.json --pattern '*.apk' --dir $build --clobber }
    $manifest = [IO.File]::ReadAllText("$build\version.json", $utf8) | ConvertFrom-Json
    $apk = (Get-Item "$build\*.apk").FullName
    if ((Get-FileHash $apk -Algorithm SHA256).Hash -ne $manifest.sha256) { throw 'APK tải về không khớp version.json' }
} else {
    Invoke-Step 'Chạy test và build APK' { .\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain -q }
    $apk = "$build\XoaKhung-$name.apk"
    Copy-Item "$out/outputs/apk/release/app-release.apk" $apk -Force
    $manifest = [pscustomobject][ordered]@{
        code = $code; name = $name; notes = $Notes
        apk = "https://github.com/$repo/releases/download/v$name/XoaKhung-$name.apk"
        sha256 = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower()
        size = (Get-Item $apk).Length
    }
}
$manifest | Add-Member ios ([ordered]@{ code = $code; name = $name; notes = $Notes }) -Force
[IO.File]::WriteAllText("$build\version.json", ($manifest | ConvertTo-Json), $utf8)
[IO.File]::WriteAllText("$build\notes.md", $Notes, $utf8)

git add -A
git diff --cached --quiet
if ($LASTEXITCODE -ne 0) {
    [IO.File]::WriteAllText("$build\commit.txt", "v${name}: $Notes`n`nCo-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`n", $utf8)
    Invoke-Step 'Commit' { git commit -q -F "$build\commit.txt" }
}
Invoke-Step 'Đẩy mã nguồn' { git push -q origin HEAD:main }

# Tạo bản nháp trước rồi mới công khai, để app không bao giờ thấy bản phát hành thiếu file.
Invoke-Step 'Tải APK lên' { & $gh release create "v$name" $apk "$build\version.json" --repo $repo --target main --title "Xóa Khung $name" --notes-file "$build\notes.md" --draft }
Invoke-Step 'Công khai bản phát hành' { & $gh release edit "v$name" --repo $repo --draft=false --latest }

New-Item -ItemType Directory -Force dist | Out-Null
Remove-Item dist/*.apk -ErrorAction SilentlyContinue
Copy-Item $apk dist/
Write-Host "Xong: https://github.com/$repo/releases/tag/v$name"
