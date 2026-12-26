<#
.SYNOPSIS
    Release Installer — Windows (x86_64) tek komut kurulum betiği.

.DESCRIPTION
    GitHub Releases üzerinden en son (veya belirtilen) Windows x86_64 arşivini
    indirir, SHA256SUMS.txt ile doğrular, %LOCALAPPDATA%\Programs\release-installer
    dizinine çıkarır ve kullanıcı PATH ortam değişkenine ekler.

.EXAMPLE
    irm https://raw.githubusercontent.com/volkanozdamar/repo-installer/main/install.ps1 | iex

.EXAMPLE
    .\install.ps1 -Version 1.0.0 -InstallDir "$env:LOCALAPPDATA\Programs\release-installer"
#>
[CmdletBinding()]
param(
    [string] $InstallDir = $env:RELEASE_INSTALLER_DIR,
    [string] $Version = $env:RELEASE_INSTALLER_VERSION,
    [string] $BaseUrl = $env:RELEASE_INSTALLER_BASE_URL,
    [switch] $NoPath
)

$ErrorActionPreference = 'Stop'
$Repo = 'volkanozdamar/repo-installer'

function Say([string] $Line) { Write-Host $Line }

function Die([string] $Line) {
    if ($PSCommandPath) {
        [Console]::Error.WriteLine("install.ps1: hata: $Line")
        exit 1
    }
    throw "install.ps1: hata: $Line"
}

function Ensure-Tls12 {
    try {
        [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
    } catch {
        # PowerShell 7+ zaten modern TLS kullanır.
    }
}

function Fetch-File([string] $Uri, [string] $OutFile) {
    if ($Uri.StartsWith('file://')) {
        $localPath = ([System.Uri]$Uri).LocalPath
        if (-not (Test-Path -LiteralPath $localPath)) {
            Die "Yerel dosya bulunamadı: $localPath"
        }
        Copy-Item -LiteralPath $localPath -Destination $OutFile -Force
        return
    }
    if (-not $Uri.StartsWith('https://')) {
        Die "Yalnızca https:// veya file:// adresleri desteklenir: $Uri"
    }
    $params = @{
        Uri     = $Uri
        OutFile = $OutFile
    }
    if ($PSVersionTable.PSVersion.Major -lt 6) {
        $params['UseBasicParsing'] = $true
    }
    Invoke-WebRequest @params
}

function Resolve-LatestVersion([string] $Repository) {
    $latestUrl = "https://github.com/$Repository/releases/latest"
    $request = [System.Net.HttpWebRequest]::Create($latestUrl)
    $request.AllowAutoRedirect = $false
    $request.UserAgent = 'release-installer-setup/1.0'
    try {
        $response = $request.GetResponse()
        try {
            $location = $response.Headers['Location']
        } finally {
            $response.Close()
        }
    } catch [System.Net.WebException] {
        $webResp = $_.Exception.Response
        if ($null -ne $webResp -and $null -ne $webResp.Headers['Location']) {
            $location = $webResp.Headers['Location']
            $webResp.Close()
        } else {
            Die "En son sürüm çözümlenemedi ($latestUrl): $($_.Exception.Message)"
        }
    }

    if ([string]::IsNullOrWhiteSpace($location) -or $location -notmatch '/tag/v?([^/]+)$') {
        Die "Beklenmeyen sürüm yönlendirmesi: $location"
    }
    return $Matches[1].TrimStart('v')
}

Ensure-Tls12

if (-not [Environment]::Is64BitOperatingSystem) {
    Die "Hazır Windows ikilisi yalnızca 64-bit (x86_64) Windows için yayınlanmaktadır."
}

if ([string]::IsNullOrWhiteSpace($InstallDir)) {
    $InstallDir = Join-Path $env:LOCALAPPDATA 'Programs\release-installer'
}

if ([string]::IsNullOrWhiteSpace($Version)) {
    $Version = Resolve-LatestVersion $Repo
} else {
    $Version = $Version.TrimStart('v')
}

$asset = "release-installer-$Version-windows-x86_64.zip"
if ([string]::IsNullOrWhiteSpace($BaseUrl)) {
    $BaseUrl = "https://github.com/$Repo/releases/download/v$Version"
} else {
    $BaseUrl = $BaseUrl.TrimEnd('/')
}

$tmpDir = Join-Path ([System.IO.Path]::GetTempPath()) ("release-installer-setup-" + [System.Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $tmpDir | Out-Null

try {
    $archivePath = Join-Path $tmpDir $asset
    $sumsPath = Join-Path $tmpDir 'SHA256SUMS.txt'

    Say "release-installer v$Version (windows-x86_64) indiriliyor..."
    Fetch-File "$BaseUrl/$asset" $archivePath

    Say "SHA256SUMS.txt doğrulanıyor..."
    Fetch-File "$BaseUrl/SHA256SUMS.txt" $sumsPath

    $expected = $null
    foreach ($line in (Get-Content -LiteralPath $sumsPath)) {
        if ($line -match '^\s*([0-9a-fA-F]{64})\s+\*?(.+?)\s*$') {
            if ($Matches[2] -eq $asset) {
                $expected = $Matches[1].ToLowerInvariant()
                break
            }
        }
    }
    if ([string]::IsNullOrWhiteSpace($expected)) {
        Die "SHA256SUMS.txt içinde $asset kaydı bulunamadı"
    }

    $actual = (Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) {
        Die "$asset SHA256 doğrulaması başarısız (beklenen: $expected, hesaplanan: $actual)"
    }
    Say "Doğrulandı: sha256 $actual"

    $extractDir = Join-Path $tmpDir 'extracted'
    Expand-Archive -LiteralPath $archivePath -DestinationPath $extractDir -Force

    $binarySource = Join-Path $extractDir 'release-installer.exe'
    if (-not (Test-Path -LiteralPath $binarySource)) {
        Die "Arşiv içinde release-installer.exe bulunamadı"
    }

    New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
    $binaryDest = Join-Path $InstallDir 'release-installer.exe'
    Copy-Item -LiteralPath $binarySource -Destination $binaryDest -Force

    if (-not $NoPath) {
        $userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
        $parts = @()
        if (-not [string]::IsNullOrWhiteSpace($userPath)) {
            $parts = $userPath.Split(';') | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
        }
        $alreadyPresent = $false
        foreach ($p in $parts) {
            if ($p.TrimEnd('\').Equals($InstallDir.TrimEnd('\'), [System.StringComparison]::OrdinalIgnoreCase)) {
                $alreadyPresent = $true
                break
            }
        }
        if (-not $alreadyPresent) {
            $newUserPath = if ([string]::IsNullOrWhiteSpace($userPath)) { $InstallDir } else { "$userPath;$InstallDir" }
            [Environment]::SetEnvironmentVariable('Path', $newUserPath, 'User')
            Say "Kullanıcı PATH değişkenine eklendi: $InstallDir"
        }
        if (-not (($env:Path -split ';') -contains $InstallDir)) {
            $env:Path = "$env:Path;$InstallDir"
        }
    }

    $verOut = & $binaryDest version
    if ($LASTEXITCODE -ne 0) {
        Die "$binaryDest çalıştırılamadı (çıkış kodu: $LASTEXITCODE)"
    }

    Say "Kuruldu: $binaryDest ($verOut)"
    if (-not $NoPath) {
        Say "Yeni bir terminal penceresinde doğrudan 'release-installer help' komutunu çalıştırabilirsiniz."
    }
} finally {
    if (Test-Path -LiteralPath $tmpDir) {
        Remove-Item -LiteralPath $tmpDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
