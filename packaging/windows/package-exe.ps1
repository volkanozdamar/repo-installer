param(
    [Parameter(Mandatory = $true)]
    [string]$Version,

    [string]$SourceExe = "build\bin\mingwX64\releaseExecutable\release-installer.exe",
    [string]$OutputDir = "build\dist"
)

$ErrorActionPreference = "Stop"

$ResolvedSource = (Resolve-Path $SourceExe).Path
New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null
$ResolvedOutput = (Resolve-Path $OutputDir).Path

# 1. Copy standalone portable EXE
$PortableExe = Join-Path $ResolvedOutput "release-installer-$Version-windows-x64-portable.exe"
Copy-Item -Path $ResolvedSource -Destination $PortableExe -Force
Write-Host "Created Windows portable EXE: $PortableExe"

# 2. Build Windows Setup Installer (.exe) via Inno Setup 6
$Iscc = $null
$IsccCmd = Get-Command "iscc" -ErrorAction SilentlyContinue
if ($IsccCmd) {
    $Iscc = $IsccCmd.Source
} else {
    $Candidates = @(
        "C:\Program Files (x86)\Inno Setup 6\ISCC.exe",
        "C:\Program Files\Inno Setup 6\ISCC.exe"
    )
    foreach ($Candidate in $Candidates) {
        if (Test-Path $Candidate) {
            $Iscc = $Candidate
            break
        }
    }
}

if (-not $Iscc) {
    throw "Inno Setup (ISCC.exe) not found. Install Inno Setup 6 to build the Windows setup installer."
}

$IssScript = Join-Path $PSScriptRoot "installer.iss"
& $Iscc "/DMyAppVersion=$Version" "/DSourceExe=$ResolvedSource" "/DOutputDir=$ResolvedOutput" $IssScript
if ($LASTEXITCODE -ne 0) {
    throw "ISCC failed with exit code $LASTEXITCODE"
}

$SetupExe = Join-Path $ResolvedOutput "release-installer-$Version-windows-x64-setup.exe"
if (-not (Test-Path $SetupExe)) {
    throw "Expected setup installer not found at $SetupExe"
}
Write-Host "Created Windows setup EXE: $SetupExe"
