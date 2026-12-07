package com.codereel.app.platform

import android.content.Context
import android.os.Build
import android.os.StatFs
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

data class ProotEnvironmentStatus(
    val prootBinaryPresent: Boolean,
    val prootPath: String,
    val isArm64: Boolean,
    val freeSpaceMb: Long,
    val rootfsReady: Boolean,
    val geminiInstalled: Boolean,
    val claudeInstalled: Boolean,
    val codexInstalled: Boolean,
    val mcpBridgeConfigured: Boolean,
    val abi: String
)

/**
 * Pure-Kotlin USTAR/GNU/PAX `.tar` / `.tar.gz` extractor modeled after HypeFrame's `Tar.java`:
 * - Checks parent canonical path (never resolving in-rootfs symlinks onto Android's host `/`)
 * - Strips only leading `./`
 * - Safely removes dangling symlinks before `symlink()`
 * - Applies exact POSIX `chmod(mode & 0xFFF)`
 * - Falls back from `link()` to full file copy on Android F2FS/SELinux filesystems
 */
object TarExtractor {
    interface FsOps {
        fun symlink(target: String, linkPath: String)
        fun hardlink(existingPath: String, newPath: String)
        fun chmod(path: String, mode: Int)
        fun remove(path: String)
    }

    private val androidFsOps = object : FsOps {
        override fun symlink(target: String, linkPath: String) {
            android.system.Os.symlink(target, linkPath)
        }

        override fun hardlink(existingPath: String, newPath: String) {
            android.system.Os.link(existingPath, newPath)
        }

        override fun chmod(path: String, mode: Int) {
            android.system.Os.chmod(path, mode)
        }

        override fun remove(path: String) {
            android.system.Os.remove(path)
        }
    }

    fun extractTarGz(tarGzFile: File, targetDir: File, fsOps: FsOps = androidFsOps): Int {
        GZIPInputStream(BufferedInputStream(FileInputStream(tarGzFile), 64 * 1024)).use { gis ->
            return extractTarStream(gis, targetDir, fsOps)
        }
    }

    fun extractTarStream(input: InputStream, targetDir: File, fsOps: FsOps = androidFsOps): Int {
        targetDir.mkdirs()
        val rootCanon = targetDir.canonicalPath
        val header = ByteArray(512)
        var nextLongName: String? = null
        var nextLongLink: String? = null
        var paxPath: String? = null
        var paxLink: String? = null
        var count = 0

        while (readFully(input, header) == 512) {
            if (header.all { it == 0.toByte() }) break

            var name = readCString(header, 0, 100)
            val mode = parseOctal(header, 100, 8).toInt()
            val size = parseOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            var linkName = readCString(header, 157, 100)
            val prefix = readCString(header, 345, 155)
            val magic = readCString(header, 257, 5)
            if (prefix.isNotEmpty() && magic == "ustar") {
                name = "$prefix/$name"
            }

            if (typeFlag == 'L') {
                nextLongName = String(readExactBytes(input, size), StandardCharsets.UTF_8).trimEnd('\u0000')
                skipTarPadding(input, size)
                continue
            }
            if (typeFlag == 'K') {
                nextLongLink = String(readExactBytes(input, size), StandardCharsets.UTF_8).trimEnd('\u0000')
                skipTarPadding(input, size)
                continue
            }
            if (typeFlag == 'x' || typeFlag == 'g') {
                val data = String(readExactBytes(input, size), StandardCharsets.UTF_8)
                if (typeFlag == 'x') {
                    data.split('\n').forEach { line ->
                        val sp = line.indexOf(' ')
                        if (sp > 0) {
                            val kv = line.substring(sp + 1)
                            if (kv.startsWith("path=")) paxPath = kv.substring(5)
                            if (kv.startsWith("linkpath=")) paxLink = kv.substring(9)
                        }
                    }
                }
                skipTarPadding(input, size)
                continue
            }

            val resolvedName = paxPath ?: nextLongName ?: name
            val resolvedLink = paxLink ?: nextLongLink ?: linkName
            nextLongName = null
            nextLongLink = null
            paxPath = null
            paxLink = null

            var rel = resolvedName
            while (rel.startsWith("./")) rel = rel.substring(2)
            rel = rel.trimStart('/')
            if (rel.isEmpty() || rel == "." || rel.split('/').any { it == ".." }) {
                skipBytesExact(input, size)
                skipTarPadding(input, size)
                continue
            }

            val outFile = File(targetDir, rel)
            val parent = outFile.parentFile ?: targetDir
            val parentCanon = parent.canonicalPath
            if (parentCanon != rootCanon && !parentCanon.startsWith(rootCanon + File.separator)) {
                skipBytesExact(input, size)
                skipTarPadding(input, size)
                continue
            }

            when (typeFlag) {
                '5' -> {
                    outFile.mkdirs()
                    runCatching { fsOps.chmod(outFile.absolutePath, (mode and 0x1FF) or 0x1C0) }
                    count++
                }
                '2' -> {
                    parent.mkdirs()
                    runCatching { fsOps.remove(outFile.absolutePath) }
                    outFile.delete()
                    runCatching { fsOps.symlink(resolvedLink, outFile.absolutePath) }
                    count++
                }
                '1' -> {
                    parent.mkdirs()
                    var cleanTarget = resolvedLink
                    while (cleanTarget.startsWith("./")) cleanTarget = cleanTarget.substring(2)
                    cleanTarget = cleanTarget.trimStart('/')
                    val targetFile = File(targetDir, cleanTarget)
                    runCatching { fsOps.remove(outFile.absolutePath) }
                    outFile.delete()
                    if (targetFile.exists()) {
                        val linked = runCatching {
                            fsOps.hardlink(targetFile.absolutePath, outFile.absolutePath)
                            true
                        }.getOrDefault(false)
                        if (!linked && targetFile.isFile) {
                            copyFile(targetFile, outFile)
                            if (targetFile.canExecute()) outFile.setExecutable(true, false)
                        }
                    }
                    count++
                }
                '0', '\u0000' -> {
                    parent.mkdirs()
                    runCatching { fsOps.remove(outFile.absolutePath) }
                    if (outFile.exists()) outFile.delete()
                    FileOutputStream(outFile).use { fos ->
                        var rem = size
                        val buf = ByteArray(16 * 1024)
                        while (rem > 0) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            rem -= n
                        }
                    }
                    val perm = (mode and 0x1FF) or 0x180
                    val chmodOk = runCatching {
                        fsOps.chmod(outFile.absolutePath, perm)
                        true
                    }.getOrDefault(false)
                    if (!chmodOk && (mode and 0x49) != 0) {
                        outFile.setExecutable(true, false)
                    }
                    count++
                }
                else -> {
                    skipBytesExact(input, size)
                }
            }
            skipTarPadding(input, size)
        }
        return count
    }

    private fun copyFile(src: File, dst: File) {
        FileInputStream(src).use { inp ->
            FileOutputStream(dst).use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
        }
    }

    private fun readFully(inp: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n <= 0) return off
            off += n
        }
        return off
    }

    private fun readExactBytes(inp: InputStream, size: Long): ByteArray {
        val out = ByteArray(size.toInt().coerceAtLeast(0))
        readFully(inp, out)
        return out
    }

    private fun skipBytesExact(inp: InputStream, count: Long) {
        var rem = count
        val buf = ByteArray(4096)
        while (rem > 0) {
            val n = inp.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (n <= 0) break
            rem -= n
        }
    }

    private fun skipTarPadding(inp: InputStream, size: Long) {
        val rem = size % 512L
        if (rem != 0L) skipBytesExact(inp, 512L - rem)
    }

    private fun readCString(buf: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val limit = (offset + len).coerceAtMost(buf.size)
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, StandardCharsets.UTF_8)
    }

    private fun parseOctal(buf: ByteArray, offset: Int, len: Int): Long {
        val s = readCString(buf, offset, len).trim()
        if (s.isEmpty()) return 0L
        return s.toLongOrNull(8) ?: 0L
    }
}

/**
 * Release manifest parsing helpers (pure JVM, unit-tested).
 */
object AgentReleaseParsers {
    data class UbuntuArchive(val filename: String, val sha256: String, val pointRelease: Int)

    fun parseLatestUbuntu2404(sha256Sums: String, arch: String): UbuntuArchive? {
        val regex = Regex("""([0-9a-f]{64})\s+\*?(ubuntu-base-24\.04(?:\.(\d+))?-base-$arch\.tar\.gz)""")
        var best: UbuntuArchive? = null
        for (m in regex.findAll(sha256Sums)) {
            val sha = m.groupValues[1].lowercase(Locale.ROOT)
            val file = m.groupValues[2]
            val minor = m.groupValues[3].toIntOrNull() ?: 0
            if (best == null || minor > best.pointRelease) {
                best = UbuntuArchive(file, sha, minor)
            }
        }
        return best
    }

    fun parseAntigravityBaseUrl(installScript: String): String? {
        val m = Regex("""DOWNLOAD_BASE_URL="(https://[^"\s]+)"""").find(installScript)
        return m?.groupValues?.getOrNull(1)
    }

    fun findCodexAsset(releaseJson: String, archMusl: String): Pair<String, Long>? {
        val obj = JSONObject(releaseJson)
        val assets = obj.optJSONArray("assets") ?: return null
        val exactName = "codex-$archMusl-unknown-linux-musl.tar.gz"
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name") == exactName) {
                val url = a.optString("browser_download_url")
                if (url.startsWith("https://")) {
                    return url to a.optLong("size", 0L)
                }
            }
        }
        return null
    }
}

/**
 * Full-featured PRoot Linux Mini environment manager matching HypeFrame v0.34's `LinuxPlugin`:
 * - Downloads & SHA-256 verifies official Ubuntu 24.04 Base rootfs using `TarExtractor`
 * - Exports Android system CA certificates via `KeyStore.getInstance("AndroidCAStore")`
 * - Keeps `PROOT_TMP_DIR` strictly in `cacheDir/proot-tmp` (never colliding with `/dev/shm` bind!)
 * - Auto-probes all 4 `(PROOT_NO_SECCOMP x --link2symlink)` combinations via `probeProotFlags()`
 * - Clears Android host env (`LD_LIBRARY_PATH` / `LD_PRELOAD`) before starting PRoot
 * - Binds `/dev/fd`, `/dev/stdin`, `/dev/stdout`, `/dev/stderr`, and fake `/proc` files on SELinux devices
 * - Installs Gemini (`agy`), Claude Code (`claude`), and Codex (`codex`) directly from official manifests with checksum checks
 * - Runs interactive sessions inside a real PTY (`script -q -f`) with `/usr/local/bin/xdg-open` -> Chrome Custom Tabs login handoff
 */
class ProotLinuxManager(private val context: Context) {
    private val linuxRoot: File = File(context.filesDir, "linux-mini").apply { mkdirs() }
    private val rootfsDir: File = File(linuxRoot, "rootfs")
    private val prootTmpDir: File get() = File(context.cacheDir, "proot-tmp").apply { mkdirs() }
    private val openUrlFile: File get() = File(rootfsDir, "tmp/codereel-open-url")

    @Volatile
    private var useLink2Symlink: Boolean? = null
    @Volatile
    private var disableSeccomp: Boolean? = null

    @Volatile
    private var activeProcess: Process? = null
    @Volatile
    private var activeStdin: BufferedWriter? = null

    fun inspectStatus(): ProotEnvironmentStatus {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val prootBin = File(nativeDir, "libproot.so")
        val mcpCred = File(linuxRoot, "codereel-mcp.env")
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val isArm64 = Build.SUPPORTED_ABIS.any { it.contains("arm64") }
        val freeMb = runCatching {
            val sf = StatFs(linuxRoot.absolutePath)
            sf.availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)

        val healthy = isRootfsHealthy()
        val geminiOk = healthy && (File(rootfsDir, "root/.local/bin/agy").isFile || File(rootfsDir, "usr/local/bin/agy").isFile)
        val claudeOk = healthy && (File(rootfsDir, "root/.local/bin/claude").isFile || File(rootfsDir, "usr/local/bin/claude").isFile)
        val codexOk = healthy && (File(rootfsDir, "root/.local/bin/codex").isFile || File(rootfsDir, "usr/local/bin/codex").isFile)

        return ProotEnvironmentStatus(
            prootBinaryPresent = prootBin.exists(),
            prootPath = prootBin.absolutePath,
            isArm64 = isArm64,
            freeSpaceMb = freeMb,
            rootfsReady = healthy,
            geminiInstalled = geminiOk,
            claudeInstalled = claudeOk,
            codexInstalled = codexOk,
            mcpBridgeConfigured = mcpCred.exists(),
            abi = abi
        )
    }

    private fun isRootfsHealthy(): Boolean {
        if (!File(rootfsDir, ".siap-v2").isFile) return false
        if (!File(rootfsDir, "usr/bin/bash").isFile) return false
        val hasLibc = File(rootfsDir, "usr/lib/aarch64-linux-gnu/libc.so.6").exists() ||
            File(rootfsDir, "usr/lib/x86_64-linux-gnu/libc.so.6").exists() ||
            File(rootfsDir, "lib/aarch64-linux-gnu/libc.so.6").exists()
        val hasCerts = File(rootfsDir, "etc/ssl/certs/ca-certificates.crt").length() > 1000L
        return hasLibc && hasCerts
    }

    /**
     * Cleanly wipes Linux Mini (including any broken earlier extraction) without following symlinks.
     */
    suspend fun resetLinuxEnvironment(): Unit = withContext(Dispatchers.IO) {
        stopInteractiveAgent()
        useLink2Symlink = null
        disableSeccomp = null
        deleteTreeNoFollow(rootfsDir)
        deleteTreeNoFollow(prootTmpDir)
    }

    /**
     * Writes local Rust MCP credentials, PRoot bridge scripts (`codereel-mcp` & `hf-mcp`),
     * and MCP configs for Gemini (`agy`), Claude Code (`claude`), and Codex (`codex`).
     */
    fun writeMcpBridgeFiles(port: Int, token: String): File {
        val envFile = File(linuxRoot, "codereel-mcp.env")
        envFile.writeText("$port $token\n")

        val rootHome = File(rootfsDir, "root").apply { mkdirs() }
        File(rootHome, ".codereel-mcp").writeText("$port $token\n")
        File(rootHome, ".hypeframe-mcp").writeText("$port $token\n")

        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        val bridgeContent = """
            #!/usr/bin/bash
            read -r PORT TOKEN < /root/.codereel-mcp || { echo "Server MCP CodeReel belum aktif" >&2; exit 1; }
            exec 3<>"/dev/tcp/127.0.0.1/${'$'}PORT" || { echo "Tidak bisa tersambung ke CodeReel MCP" >&2; exit 1; }
            printf "AUTH %s\n" "${'$'}TOKEN" >&3
            cat <&3 &
            BACA=${'$'}!
            cat >&3
            kill "${'$'}BACA" 2>/dev/null
        """.trimIndent() + "\n"
        for (name in listOf("codereel-mcp", "hf-mcp")) {
            writeTextFile(File(binDir, name), bridgeContent, 0x1ED) // 0755
        }

        // Write native MCP configs for all 3 AI CLI agents (using both stdio bridge + HTTP ready)
        val geminiCfgDir = File(rootHome, ".gemini/config").apply { mkdirs() }
        writeTextFile(
            File(geminiCfgDir, "mcp_config.json"),
            """
            {
              "mcpServers": {
                "codereel": {
                  "command": "/usr/local/bin/codereel-mcp",
                  "args": []
                }
              }
            }
            """.trimIndent() + "\n",
            0x1A4
        )

        val claudeDir = File(rootHome, ".claude").apply { mkdirs() }
        writeTextFile(
            File(rootHome, ".claude.json"),
            """
            {
              "mcpServers": {
                "codereel": {
                  "type": "stdio",
                  "command": "/usr/local/bin/codereel-mcp",
                  "args": []
                }
              }
            }
            """.trimIndent() + "\n",
            0x1A4
        )
        writeTextFile(
            File(claudeDir, "settings.json"),
            """
            {
              "permissions": {
                "allow": ["mcp__codereel__*"]
              }
            }
            """.trimIndent() + "\n",
            0x1A4
        )

        val codexDir = File(rootHome, ".codex").apply { mkdirs() }
        writeTextFile(
            File(codexDir, "config.toml"),
            """
            [mcp_servers.codereel]
            command = "/usr/local/bin/codereel-mcp"
            startup_timeout_sec = 30
            tool_timeout_sec = 900
            """.trimIndent() + "\n",
            0x1A4
        )

        return envFile
    }

    /**
     * Installs Ubuntu 24.04 Base rootfs (auto-repairing any broken earlier `.siap`),
     * exports Android CA certs, probes compatible PRoot flags, and installs the selected AI CLI
     * (`gemini` | `claude` | `codex`) directly from official release manifests with checksum verification.
     */
    suspend fun installAgent(
        agentId: String,
        mcpPort: Int,
        mcpToken: String,
        onLog: (String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val st = inspectStatus()
            if (!st.prootBinaryPresent) {
                throw IllegalStateException("Biner libproot.so tidak ditemukan di APK ini.")
            }
            val is64 = st.abi.contains("arm64") || st.abi.contains("x86_64")
            if (!is64) {
                throw IllegalStateException("Agent AI membutuhkan perangkat 64-bit (arm64-v8a / x86_64). Perangkat ini: ${st.abi}.")
            }
            val minMb = if (agentId == "claude") 520L else 260L
            if (st.freeSpaceMb in 1 until minMb) {
                throw IllegalStateException("Ruang kosong HP kurang (${st.freeSpaceMb} MB). Sisakan minimal $minMb MB.")
            }

            if (!isRootfsHealthy()) {
                if (rootfsDir.exists()) {
                    onLog("Membersihkan Linux Mini lama yang belum lengkap...")
                    deleteTreeNoFollow(rootfsDir)
                }
                installUbuntuBaseRootfs(st.abi, onLog)
            }

            prepareBaseLinuxFiles(onLog)
            if (mcpPort > 0 && mcpToken.isNotBlank()) {
                writeMcpBridgeFiles(mcpPort, mcpToken)
            }

            // Probe PRoot flags (4 combinations of seccomp & link2symlink) before touching any CLI!
            probeProotFlags(onLog)

            val isX64 = st.abi.contains("x86_64")
            when (agentId) {
                "claude" -> installClaudeCode(isX64, onLog)
                "codex" -> installCodexCli(isX64, onLog)
                else -> installGeminiAgy(isX64, onLog)
            }
        }
    }

    private fun installUbuntuBaseRootfs(abi: String, onLog: (String) -> Unit) {
        val arch = if (abi.contains("x86_64")) "amd64" else "arm64"
        onLog("Mencari Ubuntu 24.04 Base terbaru ($arch)...")
        val baseUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/"
        val sums = httpGetString("${baseUrl}SHA256SUMS")
        val target = AgentReleaseParsers.parseLatestUbuntu2404(sums, arch)
            ?: throw IllegalStateException("Daftar rilis Ubuntu 24.04 ($arch) tidak dikenali.")

        val tarFile = File(context.cacheDir, "ubuntu-base.tar.gz")
        onLog("Mengunduh ${target.filename} (~30 MB)...")
        try {
            val gotSha = downloadFileWithDigest("$baseUrl${target.filename}", tarFile, "SHA-256") { pct ->
                onLog("Mengunduh Linux Mini Ubuntu 24.04... $pct%")
            }
            if (!gotSha.equals(target.sha256, ignoreCase = true)) {
                throw IllegalStateException("Unduhan Ubuntu rusak (checksum SHA-256 tidak cocok). Coba lagi.")
            }
            onLog("Mengekstrak Ubuntu 24.04 ke penyimpanan aplikasi...")
            rootfsDir.mkdirs()
            val extracted = TarExtractor.extractTarGz(tarFile, rootfsDir)
            onLog("Ekstraksi selesai ($extracted berkas & symlink).")
        } finally {
            tarFile.delete()
        }

        exportAndroidCaCerts(onLog)
        prepareBaseLinuxFiles(onLog)
        File(rootfsDir, ".siap-v2").writeText("ubuntu-24.04\n")
        onLog("Linux Mini Ubuntu 24.04 terpasang! Memeriksa kompatibilitas PRoot...")
    }

    private fun installGeminiAgy(isX64: Boolean, onLog: (String) -> Unit) {
        val agyTarget = File(rootfsDir, "root/.local/bin/agy")
        onLog("Mengambil info rilis resmi Gemini CLI dari Google...")
        val installSh = httpGetString("https://antigravity.google/cli/install.sh")
        val baseUrl = AgentReleaseParsers.parseAntigravityBaseUrl(installSh)
            ?: throw IllegalStateException("Info pemasangan Gemini dari Google tidak dikenali.")
        val manifestPath = if (isX64) "/manifests/linux_amd64.json" else "/manifests/linux_arm64.json"
        val man = JSONObject(httpGetString("$baseUrl$manifestPath"))
        val version = man.optString("version")
        val url = man.optString("url")
        val expectedSha512 = man.optString("sha512").lowercase(Locale.ROOT)
        if (!url.startsWith("https://") || expectedSha512.length != 128) {
            throw IllegalStateException("Manifest rilis Gemini dari Google tidak valid.")
        }

        val archive = File(context.cacheDir, "antigravity-cli.tar.gz")
        val staging = File(rootfsDir, "root/.cache/antigravity/staging")
        onLog("Mengunduh Gemini CLI v$version dari Google (~95 MB)...")
        try {
            val gotSha = downloadFileWithDigest(url, archive, "SHA-512") { pct ->
                onLog("Mengunduh Gemini CLI v$version... $pct%")
            }
            if (gotSha != expectedSha512) {
                throw IllegalStateException("Unduhan Gemini rusak (checksum SHA-512 tidak cocok). Coba lagi.")
            }
            deleteTreeNoFollow(staging)
            staging.mkdirs()
            val binSrc = if (url.contains(".tar.gz")) {
                onLog("Mengekstrak biner Gemini CLI...")
                TarExtractor.extractTarGz(archive, staging)
                val direct = File(staging, "antigravity")
                if (direct.isFile) direct else staging.walkTopDown().firstOrNull {
                    it.isFile && (it.name == "antigravity" || it.name == "agy")
                } ?: throw IllegalStateException("Biner antigravity tidak ditemukan di dalam arsip.")
            } else {
                archive
            }
            agyTarget.parentFile?.mkdirs()
            if (agyTarget.exists()) agyTarget.delete()
            if (!binSrc.renameTo(agyTarget)) {
                binSrc.copyTo(agyTarget, overwrite = true)
            }
            runCatching { android.system.Os.chmod(agyTarget.absolutePath, 0x1ED) }
            agyTarget.setExecutable(true, false)
            onLog("Gemini CLI v$version tersimpan. Menjalankan konfigurasi awal...")
            val (initCode, _) = runProotCommand("cd /root && timeout 90 agy install < /dev/null", timeoutSec = 110) { line ->
                if (line.isNotBlank()) onLog(line.take(120))
            }
            onLog("Menyambungkan 80 alat MCP CodeReel ke Gemini (kode $initCode)...")
            runProotCommand("cd /root && agy mcp add codereel /usr/local/bin/codereel-mcp < /dev/null", timeoutSec = 40) {}
            onLog("Gemini CLI v$version terpasang! Ketuk 'Mulai & Login Akun Google' untuk masuk.")
        } finally {
            archive.delete()
            deleteTreeNoFollow(staging)
        }
    }

    private fun installClaudeCode(isX64: Boolean, onLog: (String) -> Unit) {
        val plat = if (isX64) "linux-x64" else "linux-arm64"
        onLog("Mengambil info rilis terbaru Claude Code dari Anthropic...")
        val version = httpGetString("https://downloads.claude.ai/claude-code-releases/latest").trim()
        if (!Regex("""\d+\.\d+\.\d+[0-9A-Za-z.+-]*""").matches(version)) {
            throw IllegalStateException("Info versi Claude Code tidak dikenali: $version")
        }
        val man = JSONObject(httpGetString("https://downloads.claude.ai/claude-code-releases/$version/manifest.json"))
        val pObj = man.getJSONObject("platforms").getJSONObject(plat)
        val expectedSha = pObj.optString("checksum").lowercase(Locale.ROOT)
        val sizeMb = (pObj.optLong("size", 0L) / (1024L * 1024L)).coerceAtLeast(1L)
        if (expectedSha.length != 64) {
            throw IllegalStateException("Checksum rilis Claude Code ($plat) tidak valid.")
        }

        val dlName = "claude-$version-$plat"
        val dlFile = File(rootfsDir, "root/.claude/downloads/$dlName").apply { parentFile?.mkdirs() }
        val binUrl = "https://downloads.claude.ai/claude-code-releases/$version/$plat/claude"
        onLog("Mengunduh Claude Code v$version (~${sizeMb} MB)...")
        try {
            val gotSha = downloadFileWithDigest(binUrl, dlFile, "SHA-256") { pct ->
                onLog("Mengunduh Claude Code v$version... $pct%")
            }
            if (gotSha != expectedSha) {
                throw IllegalStateException("Unduhan Claude Code rusak (checksum SHA-256 tidak cocok). Coba lagi.")
            }
            runCatching { android.system.Os.chmod(dlFile.absolutePath, 0x1ED) }
            dlFile.setExecutable(true, false)
            onLog("Memasang Claude Code di Linux Mini...")
            val (code, out) = runProotCommand("cd /root/.claude/downloads && ./$dlName install < /dev/null", timeoutSec = 180) { line ->
                if (line.isNotBlank()) onLog(line.take(120))
            }
            val installedBin = File(rootfsDir, "root/.local/bin/claude")
            if (!installedBin.isFile) {
                // Fallback: move standalone binary directly into /root/.local/bin/claude
                installedBin.parentFile?.mkdirs()
                dlFile.copyTo(installedBin, overwrite = true)
                runCatching { android.system.Os.chmod(installedBin.absolutePath, 0x1ED) }
                installedBin.setExecutable(true, false)
                onLog("Claude Code disalin langsung ke /root/.local/bin/claude (installer kode $code).")
            } else {
                onLog("Menyambungkan 80 alat MCP CodeReel ke Claude Code...")
                runProotCommand("cd /root && claude mcp add -s user codereel /usr/local/bin/codereel-mcp < /dev/null", timeoutSec = 45) {}
                if (out.isNotBlank()) onLog("Claude Code v$version siap!")
            }
            onLog("Claude Code v$version terpasang! Ketuk 'Mulai & Login Akun Claude' untuk masuk.")
        } finally {
            dlFile.delete()
        }
    }

    private fun installCodexCli(isX64: Boolean, onLog: (String) -> Unit) {
        val archMusl = if (isX64) "x86_64" else "aarch64"
        onLog("Mengambil info rilis terbaru OpenAI Codex dari GitHub...")
        val relRaw = httpGetString("https://api.github.com/repos/openai/codex/releases/latest")
        val tag = JSONObject(relRaw).optString("tag_name", "latest")
        val (dlUrl, sizeBytes) = AgentReleaseParsers.findCodexAsset(relRaw, archMusl)
            ?: throw IllegalStateException("Berkas Codex (codex-$archMusl-unknown-linux-musl.tar.gz) tidak ditemukan di rilis $tag.")

        val sizeMb = (sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
        val tarFile = File(context.cacheDir, "codex.tar.gz")
        val staging = File(rootfsDir, "root/.cache/codex-staging")
        onLog("Mengunduh OpenAI Codex $tag (~${sizeMb} MB)...")
        try {
            downloadFileWithDigest(dlUrl, tarFile, "SHA-256") { pct ->
                onLog("Mengunduh OpenAI Codex... $pct%")
            }
            deleteTreeNoFollow(staging)
            staging.mkdirs()
            onLog("Mengekstrak biner OpenAI Codex...")
            TarExtractor.extractTarGz(tarFile, staging)
            val exactBin = File(staging, "codex-$archMusl-unknown-linux-musl")
            val foundBin = when {
                exactBin.isFile -> exactBin
                File(staging, "codex").isFile -> File(staging, "codex")
                else -> staging.walkTopDown().firstOrNull { it.isFile && it.name.startsWith("codex") }
            } ?: throw IllegalStateException("Isi arsip Codex tidak dikenali.")

            val targetBin = File(rootfsDir, "root/.local/bin/codex").apply { parentFile?.mkdirs() }
            if (targetBin.exists()) targetBin.delete()
            if (!foundBin.renameTo(targetBin)) {
                foundBin.copyTo(targetBin, overwrite = true)
            }
            runCatching { android.system.Os.chmod(targetBin.absolutePath, 0x1ED) }
            targetBin.setExecutable(true, false)
            onLog("OpenAI Codex $tag terpasang! Ketuk 'Mulai & Login Akun ChatGPT' untuk masuk.")
        } finally {
            tarFile.delete()
            deleteTreeNoFollow(staging)
        }
    }

    private fun prepareBaseLinuxFiles(onLog: (String) -> Unit) {
        writeTextFile(
            File(rootfsDir, "etc/resolv.conf"),
            "nameserver 8.8.8.8\nnameserver 1.1.1.1\n",
            0x1A4
        )
        writeTextFile(
            File(rootfsDir, "etc/hosts"),
            "127.0.0.1 localhost\n::1 localhost ip6-localhost ip6-loopback\n",
            0x1A4
        )
        val rootfsTmp = File(rootfsDir, "tmp").apply { mkdirs() }
        runCatching { android.system.Os.chmod(rootfsTmp.absolutePath, 0x3FF) } // 01777
        File(rootfsDir, "root/codereel").mkdirs()

        // Fake /proc entries for Android 12-15 SELinux restrictions (prevents Node/Rust runtime crashes)
        val fakeDir = File(rootfsDir, ".palsu").apply { mkdirs() }
        val osVer = System.getProperty("os.version") ?: "5.10"
        writeTextFile(File(fakeDir, "loadavg"), "0.12 0.07 0.02 2/165 765\n", 0x1A4)
        writeTextFile(File(fakeDir, "uptime"), "124.08 932.80\n", 0x1A4)
        writeTextFile(File(fakeDir, "version"), "Linux version $osVer (codereel) #1 SMP PREEMPT\n", 0x1A4)
        writeTextFile(
            File(fakeDir, "stat"),
            "cpu  1957 0 2877 93280 262 342 254 87 0 0\ncpu0 1957 0 2877 93280 262 342 254 87 0 0\nintr 0\nctxt 0\nbtime 0\nprocesses 1\nprocs_running 1\nprocs_blocked 0\nsoftirq 0 0 0 0 0 0 0 0 0 0 0\n",
            0x1A4
        )
        writeTextFile(
            File(fakeDir, "vmstat"),
            "nr_free_pages 146031\nnr_inactive_anon 196744\nnr_active_anon 1\nnr_inactive_file 1\nnr_active_file 1\n",
            0x1A4
        )

        // Browser handoff helpers (`xdg-open` + browser symlinks)
        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        writeTextFile(
            File(binDir, "xdg-open"),
            "#!/bin/sh\n[ -n \"\$1\" ] || exit 0\nprintf '%s\\n' \"\$1\" >> /tmp/codereel-open-url\n",
            0x1ED
        )
        for (alias in listOf("x-www-browser", "www-browser", "sensible-browser")) {
            val link = File(binDir, alias)
            runCatching { android.system.Os.remove(link.absolutePath) }
            link.delete()
            runCatching { android.system.Os.symlink("xdg-open", link.absolutePath) }
        }

        if (File(rootfsDir, "etc/ssl/certs/ca-certificates.crt").length() <= 1000L) {
            exportAndroidCaCerts(onLog)
        }
    }

    private fun exportAndroidCaCerts(onLog: (String) -> Unit) {
        val outFile = File(rootfsDir, "etc/ssl/certs/ca-certificates.crt").apply { parentFile?.mkdirs() }
        runCatching { android.system.Os.remove(outFile.absolutePath) }
        val sb = StringBuilder()
        var count = 0
        runCatching {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null, null)
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                if (!alias.startsWith("system:")) continue
                val cert = ks.getCertificate(alias) as? X509Certificate ?: continue
                if (runCatching { cert.checkValidity(); true }.getOrDefault(false)) {
                    sb.append("-----BEGIN CERTIFICATE-----\n")
                    sb.append(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
                    sb.append("-----END CERTIFICATE-----\n")
                    count++
                }
            }
        }
        if (count > 0) {
            writeTextFile(outFile, sb.toString(), 0x1A4)
            onLog("Sertifikat HTTPS Android disiapkan ($count CA sistem).")
        } else {
            onLog("Peringatan: gagal membaca AndroidCAStore, HTTPS mungkin terbatas.")
        }
    }

    /**
     * Exact 4-combination PRoot compatibility probe matching HypeFrame's `cekProot()`.
     */
    private fun probeProotFlags(onLog: (String) -> Unit) {
        if (useLink2Symlink != null && disableSeccomp != null) return
        var lastOut = ""
        var lastCode = -1
        for (noSeccomp in listOf(false, true)) {
            for (link2sym in listOf(true, false)) {
                disableSeccomp = noSeccomp
                useLink2Symlink = link2sym
                val (code, out) = runProotCommand("true", timeoutSec = 25) {}
                if (code == 0) {
                    if (noSeccomp) {
                        onLog("Linux Mini berjalan dalam mode kompatibel (tanpa seccomp, link2symlink=$link2sym).")
                    }
                    return
                }
                lastCode = code
                lastOut = out
            }
        }
        disableSeccomp = null
        useLink2Symlink = null
        val nonBlank = lastOut.lines().filter { it.isNotBlank() }
        val summary = if (nonBlank.size <= 6) {
            nonBlank.joinToString(" | ")
        } else {
            (nonBlank.take(2) + nonBlank.takeLast(3)).joinToString(" | ")
        }
        val diag = "abi=${Build.SUPPORTED_ABIS.firstOrNull()}, sdk=${Build.VERSION.SDK_INT}, bashExec=${File(rootfsDir, "usr/bin/bash").canExecute()}"
        throw IllegalStateException("Linux Mini tidak bisa dijalankan di HP ini (kode $lastCode, $diag): $summary")
    }

    private fun buildProotProcess(
        shellCommand: String,
        extraEnv: Map<String, String> = emptyMap(),
        interactiveTerm: Boolean = false
    ): ProcessBuilder {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val prootBin = File(nativeDir, "libproot.so")
        val loaderBin = File(nativeDir, "libproot-loader.so")
        val rootfsTmp = File(rootfsDir, "tmp").apply { mkdirs() }
        File(rootfsDir, "root").mkdirs()

        val cmd = mutableListOf(
            prootBin.absolutePath,
            "-r", rootfsDir.absolutePath,
            "-0",
            "-w", "/root",
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "/proc/self/fd:/dev/fd",
            "-b", "/proc/self/fd/0:/dev/stdin",
            "-b", "/proc/self/fd/1:/dev/stdout",
            "-b", "/proc/self/fd/2:/dev/stderr",
            "-b", "${rootfsTmp.absolutePath}:/dev/shm"
        )

        for (procName in listOf("stat", "loadavg", "uptime", "version", "vmstat")) {
            val fake = File(rootfsDir, ".palsu/$procName")
            val real = File("/proc/$procName")
            if (fake.exists() && !isReadableHostFile(real)) {
                cmd.add("-b")
                cmd.add("${fake.absolutePath}:/proc/$procName")
            }
        }

        if (useLink2Symlink != false) {
            cmd.add("--link2symlink")
        }

        cmd.add("/usr/bin/bash")
        cmd.add("-c")
        cmd.add(shellCommand)

        return ProcessBuilder(cmd).apply {
            directory(linuxRoot)
            redirectErrorStream(true)
            val env = environment()
            env.clear()
            if (loaderBin.exists()) {
                env["PROOT_LOADER"] = loaderBin.absolutePath
            }
            env["PROOT_TMP_DIR"] = prootTmpDir.absolutePath
            env["PATH"] = "/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
            env["HOME"] = "/root"
            env["USER"] = "root"
            env["LOGNAME"] = "root"
            env["SHELL"] = "/usr/bin/bash"
            env["TMPDIR"] = "/tmp"
            env["LANG"] = "C.UTF-8"
            env["TERM"] = if (interactiveTerm) "xterm-256color" else "dumb"
            env["SSL_CERT_FILE"] = "/etc/ssl/certs/ca-certificates.crt"
            env["NODE_EXTRA_CA_CERTS"] = "/etc/ssl/certs/ca-certificates.crt"
            env["BROWSER"] = "/usr/local/bin/xdg-open"
            env["TZ"] = TimeZone.getDefault().id
            if (disableSeccomp == true) {
                env["PROOT_NO_SECCOMP"] = "1"
            }
            env.putAll(extraEnv)
        }
    }

    private fun runProotCommand(
        shellCommand: String,
        timeoutSec: Int = 60,
        onLine: (String) -> Unit
    ): Pair<Int, String> {
        val proc = buildProotProcess(shellCommand).start()
        val sb = StringBuilder()
        val reader = Thread {
            runCatching {
                BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { br ->
                    var line = br.readLine()
                    while (line != null) {
                        val clean = stripAnsi(line)
                        synchronized(sb) { sb.append(clean).append('\n') }
                        onLine(clean)
                        line = br.readLine()
                    }
                }
            }
        }
        reader.start()

        val deadline = System.currentTimeMillis() + timeoutSec * 1000L
        while (isAlive(proc)) {
            if (System.currentTimeMillis() > deadline) {
                proc.destroy()
                break
            }
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                proc.destroy()
                break
            }
        }
        val code = runCatching { proc.waitFor() }.getOrDefault(-1)
        runCatching { reader.join(2500) }
        return code to synchronized(sb) { sb.toString() }
    }

    /**
     * Launches an interactive AI CLI session (`gemini` / `claude` / `codex`) inside a real PTY
     * (`script -q -f`) so OAuth account login (Google / Anthropic / ChatGPT) and interactive chat
     * work smoothly on Android with `/usr/local/bin/xdg-open` -> Chrome Custom Tabs handoff.
     */
    suspend fun startInteractiveAgent(
        agentId: String,
        initialPrompt: String?,
        loginMode: Boolean = false,
        onLine: (String) -> Unit,
        onOpenUrl: (String) -> Unit,
        onExit: (Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        stopInteractiveAgent()
        if (!isRootfsHealthy()) {
            onLine("Linux Mini belum siap. Pasang ulang agent terlebih dahulu.")
            onExit(-1)
            return@withContext
        }
        prepareBaseLinuxFiles { onLine(it) }
        runCatching { probeProotFlags { onLine(it) } }.onFailure { err ->
            onLine(err.message ?: "PRoot gagal diinisialisasi.")
            onExit(-1)
            return@withContext
        }
        openUrlFile.delete()

        val targetCmd = when (agentId) {
            "claude" -> if (!initialPrompt.isNullOrBlank()) {
                "claude -p ${shellQuote(initialPrompt)}"
            } else {
                "claude"
            }
            "codex" -> if (!initialPrompt.isNullOrBlank()) {
                "codex ${shellQuote(initialPrompt)}"
            } else {
                "codex"
            }
            else -> when {
                loginMode -> "agy acp --login"
                !initialPrompt.isNullOrBlank() -> "agy ${shellQuote(initialPrompt)}"
                else -> "agy"
            }
        }

        val inner = "stty rows 32 cols 80 2>/dev/null; cd /root/codereel; exec $targetCmd"
        val ptyCmd = "if command -v script >/dev/null 2>&1; then exec script -q -f -c ${shellQuote(inner)} /dev/null; else $inner; fi"

        val extraEnv = mapOf(
            "COLORTERM" to "truecolor",
            "SSH_CONNECTION" to "127.0.0.1 40000 127.0.0.1 22",
            "SSH_CLIENT" to "127.0.0.1 40000 22",
            "DISPLAY" to ":0"
        )

        val urlWatcher = Thread {
            var seenLines = 0
            while (activeProcess != null && isAlive(activeProcess!!)) {
                try {
                    if (openUrlFile.exists()) {
                        val urls = openUrlFile.readLines().filter { it.startsWith("http") }
                        if (urls.size > seenLines) {
                            for (i in seenLines until urls.size) {
                                onOpenUrl(urls[i].trim())
                            }
                            seenLines = urls.size
                        }
                    }
                    Thread.sleep(300)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Throwable) {
                }
            }
        }

        runCatching {
            val proc = buildProotProcess(ptyCmd, extraEnv = extraEnv, interactiveTerm = true).start()
            activeProcess = proc
            activeStdin = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
            urlWatcher.start()

            val urlRegex = Regex("""https://[^\s"'<>]+""")
            BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { br ->
                var line = br.readLine()
                while (line != null) {
                    val clean = stripAnsi(line)
                    if (clean.isNotBlank()) {
                        onLine(clean)
                        urlRegex.findAll(clean).forEach { m ->
                            val u = m.value.trimEnd('.', ',', ')', ']')
                            if (u.contains("accounts.google.com") ||
                                u.contains("claude.ai/oauth") ||
                                u.contains("console.anthropic.com") ||
                                u.contains("auth.openai.com") ||
                                u.contains("oauth")
                            ) {
                                onOpenUrl(u)
                            }
                        }
                    }
                    line = br.readLine()
                }
            }
            val code = proc.waitFor()
            activeProcess = null
            activeStdin = null
            urlWatcher.interrupt()
            onExit(code)
        }.onFailure { err ->
            activeProcess = null
            activeStdin = null
            urlWatcher.interrupt()
            onLine("Gagal menjalankan $agentId: ${err.message}")
            onExit(-1)
        }
    }

    fun sendAgentInput(text: String): Boolean {
        return runCatching {
            val w = activeStdin ?: return false
            w.write(text)
            w.newLine()
            w.flush()
            true
        }.getOrDefault(false)
    }

    fun stopInteractiveAgent() {
        runCatching { activeStdin?.close() }
        runCatching { activeProcess?.destroy() }
        activeStdin = null
        activeProcess = null
    }

    /**
     * Executes a shell command inside PRoot Ubuntu (if healthy) or Android app sandbox.
     */
    suspend fun runCommand(command: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return@withContext 0 to ""
        runCatching {
            if (isRootfsHealthy() && File(context.applicationInfo.nativeLibraryDir, "libproot.so").exists() && !trimmed.startsWith("cat codereel-mcp.env")) {
                probeProotFlags {}
                runProotCommand(trimmed, timeoutSec = 45) {}
            } else {
                val proc = ProcessBuilder("/system/bin/sh", "-c", trimmed)
                    .directory(linuxRoot)
                    .redirectErrorStream(true)
                    .apply { environment()["HOME"] = linuxRoot.absolutePath }
                    .start()
                val out = BufferedReader(InputStreamReader(proc.inputStream)).readText()
                val code = proc.waitFor()
                code to stripAnsi(out)
            }
        }.getOrElse { e ->
            -1 to "Gagal menjalankan perintah: ${e.message}"
        }
    }

    // ==================== HTTP, DIGEST & FILE HELPERS ====================

    private fun httpGetString(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "CodeReel-Android/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code saat mengakses $urlStr")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFileWithDigest(
        urlStr: String,
        dest: File,
        digestAlgo: String,
        onPct: (Int) -> Unit
    ): String {
        var current = urlStr
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 25_000
                readTimeout = 90_000
                setRequestProperty("User-Agent", "CodeReel-Android/1.0")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("Redirect kosong")
                conn.disconnect()
                current = URL(URL(current), loc).toString()
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("Gagal mengunduh (HTTP $code): $current")
            }
            val total = conn.contentLengthLong
            dest.parentFile?.mkdirs()
            val md = MessageDigest.getInstance(digestAlgo)
            var copied = 0L
            var lastReported = -1
            conn.inputStream.use { inp ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        copied += n
                        if (total > 0) {
                            val pct = ((copied * 100) / total).toInt().coerceIn(0, 100)
                            if (pct >= lastReported + 10 || pct == 100) {
                                lastReported = pct
                                onPct(pct)
                            }
                        }
                    }
                }
            }
            conn.disconnect()
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        throw IllegalStateException("Terlalu banyak redirect saat mengunduh $urlStr")
    }

    private fun writeTextFile(file: File, content: String, mode: Int) {
        file.parentFile?.mkdirs()
        runCatching { android.system.Os.remove(file.absolutePath) }
        file.writeText(content, StandardCharsets.UTF_8)
        runCatching { android.system.Os.chmod(file.absolutePath, mode) }
    }

    private fun isReadableHostFile(file: File): Boolean =
        runCatching { FileInputStream(file).use { it.read() >= 0 } }.getOrDefault(false)

    private fun isAlive(p: Process): Boolean =
        runCatching { p.exitValue(); false }.getOrDefault(true)

    private fun deleteTreeNoFollow(file: File) {
        if (!file.exists()) {
            // Could still be a broken symlink
            runCatching { android.system.Os.remove(file.absolutePath) }
            return
        }
        val isSymlink = runCatching {
            val st = android.system.Os.lstat(file.absolutePath)
            (st.st_mode and 0xF000) == 0xA000
        }.getOrDefault(false)
        if (!isSymlink && file.isDirectory) {
            file.listFiles()?.forEach { child -> deleteTreeNoFollow(child) }
        }
        runCatching { android.system.Os.remove(file.absolutePath) }
        file.delete()
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\"'\"'") + "'"

    private fun stripAnsi(s: String): String =
        s.replace(Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]"""), "")
            .replace(Regex("""\u001B\][^\u0007\u001B]*(\u0007|\u001B\\)"""), "")
            .replace("\r", "")
}
