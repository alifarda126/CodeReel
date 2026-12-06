# Build & Test Instructions — HypeFrame Rust

## Prerequisites

- **Rust**: `rustup` + `cargo` (tested with Rust 1.100.1)
  - Host toolchain: `x86_64-pc-windows-gnu` (with WinLibs MinGW-w64 GCC) or `x86_64-pc-windows-msvc`
  - Android targets:
    ```powershell
    rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
    ```
- **Android SDK & NDK**:
  - JDK 17 (`JAVA_HOME`)
  - Android SDK (`compileSdk = 35`, `build-tools 36.0.0`)
  - Android NDK 28 (`28.2.13676358`)

## 1. Run All Rust Unit & Integration Tests

```powershell
cd rust-core
cargo test --workspace
```

## 2. Regenerate Kotlin UniFFI Bindings (if FFI signatures change)

```powershell
cd rust-core
cargo build -p hypeframe-ffi
cargo run -p hypeframe-ffi --bin uniffi-bindgen -- generate `
  --library target\debug\hypeframe_ffi.dll `
  --language kotlin `
  --out-dir ..\android\app\src\main\java
```

## 3. Cross-Compile Rust Native Libraries (`libhypeframe_ffi.so`) for Android

```powershell
powershell -ExecutionPolicy Bypass -File scripts\build-android-rust.ps1
```

This builds release `.so` libraries for `arm64-v8a`, `armeabi-v7a`, and `x86_64` and copies them into `android/app/src/main/jniLibs/<abi>/libhypeframe_ffi.so`.

## 4. Run Android JVM Tests & Assemble Installable APK

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

Output APK:
- `android/app/build/outputs/apk/debug/app-debug.apk`

Install side-by-side next to reference `HypeFrame-0.34.apk` via ADB:

```powershell
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
```
