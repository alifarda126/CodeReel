param(
    [string]$NdkHome = "C:\Users\farda\AppData\Local\Android\Sdk\ndk\28.2.13676358",
    [string[]]$Targets = @("aarch64-linux-android", "armeabi-v7a", "x86_64-linux-android")
)

$ErrorActionPreference = "Stop"
$cargoBin = "$env:USERPROFILE\.cargo\bin"
$mingwDirs = @(Get-ChildItem "$env:LOCALAPPDATA\Microsoft\WinGet\Packages" -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -like "*WinLibs*" } | ForEach-Object { Get-ChildItem $_.FullName -Recurse -Filter "gcc.exe" -ErrorAction SilentlyContinue | Select-Object -First 1 } | ForEach-Object { $_.DirectoryName })
$ndkBin = Join-Path $NdkHome "toolchains\llvm\prebuilt\windows-x86_64\bin"

$env:PATH = (@($cargoBin, $ndkBin) + $mingwDirs | Where-Object { $_ -and (Test-Path $_) }) -join ";" + ";" + $env:PATH
$env:AR_aarch64_linux_android = Join-Path $ndkBin "llvm-ar.exe"
$env:AR_armv7_linux_androideabi = Join-Path $ndkBin "llvm-ar.exe"
$env:AR_x86_64_linux_android = Join-Path $ndkBin "llvm-ar.exe"

$env:CC_aarch64_linux_android = Join-Path $ndkBin "aarch64-linux-android24-clang.cmd"
$env:CC_armv7_linux_androideabi = Join-Path $ndkBin "armv7a-linux-androideabi24-clang.cmd"
$env:CC_x86_64_linux_android = Join-Path $ndkBin "x86_64-linux-android24-clang.cmd"

$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = Join-Path $ndkBin "aarch64-linux-android24-clang.cmd"
$env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER = Join-Path $ndkBin "armv7a-linux-androideabi24-clang.cmd"
$env:CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER = Join-Path $ndkBin "x86_64-linux-android24-clang.cmd"

$root = Split-Path -Parent $PSScriptRoot
$rustDir = Join-Path $root "rust-core"
$jniDir = Join-Path $root "android\app\src\main\jniLibs"

$abiMap = @(
    @{ Rust = "aarch64-linux-android"; Abi = "arm64-v8a" },
    @{ Rust = "armv7-linux-androideabi"; Abi = "armeabi-v7a" },
    @{ Rust = "x86_64-linux-android"; Abi = "x86_64" }
)

Push-Location $rustDir
try {
    foreach ($entry in $abiMap) {
        $triple = $entry.Rust
        $abi = $entry.Abi
        Write-Host "=== Cross-compiling libcodereel_ffi.so for $triple ($abi) ==="
        cargo build -p hypeframe-ffi --release --target $triple
        if ($LASTEXITCODE -ne 0) { throw "Cargo build failed for $triple" }
        $soSrc = Join-Path $rustDir "target\$triple\release\libcodereel_ffi.so"
        $soDstDir = Join-Path $jniDir $abi
        New-Item -ItemType Directory -Force -Path $soDstDir | Out-Null
        Copy-Item $soSrc (Join-Path $soDstDir "libcodereel_ffi.so") -Force
        Write-Host "Copied -> $soDstDir\libcodereel_ffi.so ($((Get-Item (Join-Path $soDstDir 'libcodereel_ffi.so')).Length) bytes)"
    }
} finally {
    Pop-Location
}
