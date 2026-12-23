# REBUILD one-click build
# Usage:
#   .\build.ps1
#   .\build.ps1 -mob
#   .\build.ps1 -mob -mobdir D:\path\rebuild-mob
#   Linux/Unix: ./build.sh  (same options)

param(
    [switch]$Mob,
    [string]$MobDir = "$PSScriptRoot\..\rebuild-mob"
)

$ErrorActionPreference = "Stop"

$NodeVersion  = "v20.18.0"
# $NodeDistUrl = "https://mirrors.tuna.tsinghua.edu.cn/nodejs-release"
$NodeDistUrl  = "https://nodejs.org/dist"
$NodeDir      = "$PSScriptRoot\.deploy\node"

function Ensure-Node {
    # 1) system node on PATH
    if (Get-Command node -ErrorAction SilentlyContinue) {
        Write-Host "Using system Node: $(& node --version)" -ForegroundColor DarkGray
        return
    }
    # 2) previously downloaded portable node
    if (Test-Path "$NodeDir\node.exe") {
        $env:Path = "$NodeDir;$env:Path"
        Write-Host "Using portable Node: $(& node --version)" -ForegroundColor DarkGray
        return
    }
    # 3) download portable node
    $arch = if ([Environment]::Is64BitOperatingSystem) { "win-x64" } else { "win-x86" }
    $zip  = "node-$NodeVersion-$arch.zip"
    $url  = "$NodeDistUrl/$NodeVersion/$zip"
    $tmpZip = "$env:TEMP\$zip"
    $tmp    = "$NodeDir.tmp"
    Write-Host "Node.js not found. Downloading portable $NodeVersion ($arch) ..." -ForegroundColor Cyan
    Invoke-WebRequest -Uri $url -OutFile $tmpZip -UseBasicParsing
    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
    Expand-Archive -Path $tmpZip -DestinationPath $tmp -Force
    Remove-Item $tmpZip -Force
    New-Item -ItemType Directory -Force -Path $NodeDir | Out-Null
    $top = Get-ChildItem $tmp -Directory | Select-Object -First 1
    Get-ChildItem $top.FullName | Move-Item -Destination $NodeDir -Force
    Remove-Item $tmp -Recurse -Force
    $env:Path = "$NodeDir;$env:Path"
    Write-Host "Installed portable Node: $(& node --version)" -ForegroundColor Green
}

Ensure-Node

# webpack 4 / legacy babel toolchains hash with md4, which OpenSSL 3 (Node 17+) rejects
$nodeMajor = [int]("$(& node --version)".TrimStart('v') -split '\.')[0]
if ($nodeMajor -ge 17) {
    $env:NODE_OPTIONS = "$env:NODE_OPTIONS --openssl-legacy-provider".Trim()
}

$H5AppDir = "$PSScriptRoot\src\main\resources\public\h5app"
$H5AppBak = "$PSScriptRoot\.deploy\h5app.bak"
$H5AppBackedUp = $false

function Restore-H5App {
    if ($script:H5AppBackedUp -and (Test-Path $H5AppBak)) {
        if (Test-Path $H5AppDir) { Remove-Item $H5AppDir -Recurse -Force }
        Move-Item $H5AppBak $H5AppDir
    }
}

try {
    if ($Mob) {
        if (Test-Path "$MobDir\package.json") {
            Push-Location $MobDir
            try {
                yarn install
                yarn build
            }
            finally {
                Pop-Location
            }
            if (Test-Path $H5AppBak) { Remove-Item $H5AppBak -Recurse -Force }
            if (Test-Path $H5AppDir) {
                New-Item -ItemType Directory -Force -Path (Split-Path $H5AppBak) | Out-Null
                Move-Item $H5AppDir $H5AppBak
                $H5AppBackedUp = $true
            }
            New-Item -ItemType Directory -Force -Path $H5AppDir | Out-Null
            robocopy "$MobDir\build" $H5AppDir /MIR /NJH /NJS /NFL /NDL
        }
        else {
            Write-Warning "rebuild-mob not found at '$MobDir', skip building h5app. Use -mobdir to specify the path."
        }
    }

    & "$PSScriptRoot\mvnw.cmd" clean package -DskipTests
    if ($LASTEXITCODE -ne 0) { throw "Maven build failed" }
}
finally {
    Restore-H5App
}

Write-Host "Done: $PSScriptRoot\target\rebuild.jar" -ForegroundColor Green
