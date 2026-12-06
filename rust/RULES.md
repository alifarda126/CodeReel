# Project Rules & Invariants

1. **Zero Hardcoded Secrets**: No API keys, OAuth client secrets, JWTs, or private tokens may ever be hardcoded in Rust, Kotlin, XML, assets, or logs. All secrets flow through `SecretStore` (Android Keystore) or `.env` placeholders.
2. **No Dummy Interactions**: Every visible button, tab, form, modal, toggle, and tool call must connect to real Rust logic or Android platform APIs with observable state changes and clear error feedback.
3. **Graceful Offline/Mock Mode**: When `API_BASE_URL` points to a placeholder/unreachable host or mock mode is enabled, Backend features (Prompts, Auth, Cloud Backup, Pro, TikTok) must operate cleanly against deterministic local mock responses while flagging mock status transparently.
4. **No Unchecked Panics Across FFI**: Rust FFI boundaries (`hypeframe-ffi`) must return typed `Result<T, HypeFrameError>` — never `unwrap()`/`expect()`/`panic!()` on user, network, or database input.
5. **Exact Theme & Typography Fidelity**: Preserve all 4 themes (`Light`, `Nila #14122B`, `Arang #121316`, `Hitam #000000`), exact accent yellow (`#FFC83D`), indigo (`#4A4AF4`), green (`#1F8A4C`), clip cyan (`#4EB5CF`), `48dp` minimum touch targets, `14dp` button radius, and edge-to-edge system bar insets.
6. **Strict Verification**: All Rust crates must pass `cargo test` and `cargo clippy --all-targets`; Android must cross-compile Rust `.so` libraries for Android ABIs and build a real installable `.apk` via Gradle.
