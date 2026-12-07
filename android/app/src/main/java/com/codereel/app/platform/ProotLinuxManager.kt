package com.codereel.app.platform

import android.content.Context
import android.os.Build
import android.os.StatFs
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
 * Full-featured PRoot Linux Mini environment manager matching HypeFrame v0.34's `LinuxPlugin`:
 * - Downloads & extracts official Ubuntu 24.04 Base rootfs (arm64 / amd64) with pure-Kotlin USTAR/PAX Tar extractor
 * - Exports Android CA certificates so HTTPS works seamlessly inside PRoot
 * - Installs official Gemini/Antigravity CLI (`agy`), Anthropic Claude Code (`claude`), and OpenAI Codex (`codex`)
 * - Bridges `/usr/local/bin/xdg-open` -> Android Chrome Custom Tabs so users log in directly with Google / Claude / ChatGPT accounts
 * - Auto-configures each CLI to connect to CodeReel's Universal Rust MCP Server (`http://127.0.0.1:<port>/mcp`)
 */
class ProotLinuxManager(private val context: Context) {
    private val linuxRoot: File = File(context.filesDir, "linux-mini").apply { mkdirs() }
    private val rootfsDir: File = File(linuxRoot, "rootfs")
    private val tmpDir: File = File(linuxRoot, "tmp").apply { mkdirs() }
    private val openUrlFile: File get() = File(rootfsDir, "tmp/codereel-open-url")

    @Volatile
    private var activeProcess: Process? = null
    @Volatile
    private var activeStdin: BufferedWriter? = null

    fun inspectStatus(): ProotEnvironmentStatus {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val prootBin = File(nativeDir, "libproot.so")
        val readyMarker = File(rootfsDir, ".siap")
        val mcpCred = File(linuxRoot, "codereel-mcp.env")
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val isArm64 = Build.SUPPORTED_ABIS.any { it.contains("arm64") }
        val freeMb = runCatching {
            val sf = StatFs(linuxRoot.absolutePath)
            sf.availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)

        val geminiOk = File(rootfsDir, "root/.local/bin/agy").exists()
            || File(rootfsDir, "usr/local/bin/agy").exists()
            || File(rootfsDir, "usr/local/bin/gemini").exists()
        val claudeOk = File(rootfsDir, "usr/local/bin/claude").exists()
            || File(rootfsDir, "root/.local/bin/claude").exists()
        val codexOk = File(rootfsDir, "usr/local/bin/codex").exists()
            || File(rootfsDir, "root/.local/bin/codex").exists()

        return ProotEnvironmentStatus(
            prootBinaryPresent = prootBin.exists(),
            prootPath = prootBin.absolutePath,
            isArm64 = isArm64,
            freeSpaceMb = freeMb,
            rootfsReady = readyMarker.exists(),
            geminiInstalled = geminiOk,
            claudeInstalled = claudeOk,
            codexInstalled = codexOk,
            mcpBridgeConfigured = mcpCred.exists(),
            abi = abi
        )
    }

    /**
     * Writes local Rust MCP credentials, legacy bridge scripts (`codereel-mcp` & `hf-mcp`),
     * and native HTTP MCP client configs for Gemini (`agy`), Claude Code (`claude`), and Codex (`codex`).
     */
    fun writeMcpBridgeFiles(port: Int, token: String): File {
        val envFile = File(linuxRoot, "codereel-mcp.env")
        envFile.writeText("$port $token\n")

        val rootHome = File(rootfsDir, "root").apply { mkdirs() }
        File(rootHome, ".codereel-mcp").writeText("$port $token\n")

        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        val bridgeContent = """
            #!/bin/bash
            read -r PORT TOKEN < /root/.codereel-mcp || { echo "MCP lokal belum aktif" >&2; exit 1; }
            exec 3<>/dev/tcp/127.0.0.1/"${'$'}PORT"
            printf "AUTH %s\n" "${'$'}TOKEN" >&3
            cat <&3 &
            cat >&3
        """.trimIndent() + "\n"
        for (name in listOf("codereel-mcp", "hf-mcp")) {
            File(binDir, name).apply {
                writeText(bridgeContent)
                setExecutable(true, false)
            }
        }

        // Write native MCP HTTP configs for all 3 AI CLI agents!
        val mcpUrl = "http://127.0.0.1:$port/mcp"
        val geminiCfgDir = File(rootHome, ".gemini/config").apply { mkdirs() }
        File(geminiCfgDir, "mcp_config.json").writeText(
            """
            {
              "mcpServers": {
                "codereel": {
                  "httpUrl": "$mcpUrl",
                  "url": "$mcpUrl",
                  "headers": {
                    "Authorization": "Bearer $token"
                  }
                }
              }
            }
            """.trimIndent() + "\n"
        )

        val claudeDir = File(rootHome, ".claude").apply { mkdirs() }
        File(rootHome, ".claude.json").writeText(
            """
            {
              "mcpServers": {
                "codereel": {
                  "type": "http",
                  "url": "$mcpUrl",
                  "headers": {
                    "Authorization": "Bearer $token"
                  }
                }
              }
            }
            """.trimIndent() + "\n"
        )
        File(claudeDir, "settings.json").writeText(
            """
            {
              "permissions": {
                "allow": ["mcp__codereel__*"]
              }
            }
            """.trimIndent() + "\n"
        )

        val codexDir = File(rootHome, ".codex").apply { mkdirs() }
        File(codexDir, "config.toml").writeText(
            """
            [mcp_servers.codereel]
            url = "$mcpUrl?token=$token"
            """.trimIndent() + "\n"
        )

        return envFile
    }

    /**
     * Installs Ubuntu 24.04 Base rootfs + CA certs + xdg-open browser handoff + selected AI CLI
     * (`gemini` | `claude` | `codex`).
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
            if (st.freeSpaceMb in 1..219) {
                throw IllegalStateException("Ruang kosong HP kurang (${st.freeSpaceMb} MB). Sisakan minimal 250 MB.")
            }

            if (!st.rootfsReady) {
                installUbuntuBaseRootfs(st.abi, onLog)
            }

            ensureSupportScripts()
            if (mcpPort > 0 && mcpToken.isNotBlank()) {
                writeMcpBridgeFiles(mcpPort, mcpToken)
            }

            val archUbuntu = if (st.abi.contains("x86_64")) "x64" else "arm64"
            val archMusl = if (st.abi.contains("x86_64")) "x86_64" else "aarch64"

            when (agentId) {
                "claude" -> {
                    onLog("Mengambil versi rilis terbaru Claude Code dari Anthropic...")
                    val latest = httpGetString("https://downloads.claude.ai/claude-code-releases/latest").trim()
                    onLog("Mengunduh Claude Code v$latest ($archUbuntu)...")
                    val binUrl = "https://downloads.claude.ai/claude-code-releases/$latest/linux-$archUbuntu/claude"
                    val outBin = File(rootfsDir, "usr/local/bin/claude").apply { parentFile?.mkdirs() }
                    downloadFile(binUrl, outBin) { pct -> onLog("Mengunduh Claude Code... $pct%") }
                    outBin.setExecutable(true, false)
                    onLog("Claude Code v$latest terpasang! Siap login dengan akun Anthropic/Claude-mu.")
                }
                "codex" -> {
                    onLog("Mengambil info rilis terbaru OpenAI Codex dari GitHub...")
                    val relJson = JSONObject(httpGetString("https://api.github.com/repos/openai/codex/releases/latest"))
                    val assets = relJson.optJSONArray("assets")
                    val wantedSuffix = "codex-$archMusl-unknown-linux-musl.tar.gz"
                    var dlUrl: String? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            val name = a.optString("name")
                            if (name.endsWith(wantedSuffix) || (name.contains("codex-$archMusl") && name.endsWith(".tar.gz"))) {
                                dlUrl = a.optString("browser_download_url")
                                break
                            }
                        }
                    }
                    if (dlUrl.isNullOrBlank()) {
                        throw IllegalStateException("Aset rilis Codex ($wantedSuffix) tidak ditemukan di GitHub.")
                    }
                    val tarFile = File(tmpDir, "codex.tar.gz")
                    onLog("Mengunduh OpenAI Codex ($archMusl)...")
                    downloadFile(dlUrl, tarFile) { pct -> onLog("Mengunduh Codex... $pct%") }
                    onLog("Mengekstrak biner Codex...")
                    val stageDir = File(tmpDir, "codex-stage").apply { deleteRecursively(); mkdirs() }
                    extractTarGz(tarFile, stageDir)
                    val foundBin = stageDir.walkTopDown().firstOrNull {
                        it.isFile && (it.name == "codex" || it.name.startsWith("codex-$archMusl"))
                    } ?: throw IllegalStateException("Biner codex tidak ditemukan di dalam arsip.")
                    val targetBin = File(rootfsDir, "usr/local/bin/codex").apply { parentFile?.mkdirs() }
                    foundBin.copyTo(targetBin, overwrite = true)
                    targetBin.setExecutable(true, false)
                    tarFile.delete()
                    stageDir.deleteRecursively()
                    onLog("OpenAI Codex terpasang! Siap login dengan akun ChatGPT/OpenAI-mu.")
                }
                else -> {
                    // Gemini / Antigravity CLI (`agy`) via official installer script inside PRoot Ubuntu
                    onLog("Menyiapkan utilitas HTTPS (curl & ca-certificates) di Linux Mini...")
                    val prep = runProotCommand(
                        "command -v curl >/dev/null 2>&1 || (apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends curl ca-certificates)",
                        onLine = { line -> if (line.isNotBlank()) onLog(line.take(120)) }
                    )
                    if (prep != 0) {
                        onLog("Info: apt persiapan kode $prep, melanjutkan unduhan skrip Gemini...")
                    }
                    onLog("Mengunduh & memasang Gemini CLI (Antigravity) ~130 MB...")
                    val scriptFile = File(rootfsDir, "tmp/install-agy.sh").apply { parentFile?.mkdirs() }
                    downloadFile("https://antigravity.google/cli/install.sh", scriptFile) { pct ->
                        if (pct == 100) onLog("Skrip installer Gemini diterima, memulai pemasangan...")
                    }
                    scriptFile.setExecutable(true, false)
                    val code = runProotCommand(
                        "bash /tmp/install-agy.sh",
                        onLine = { line -> if (line.isNotBlank()) onLog(line.take(140)) }
                    )
                    scriptFile.delete()
                    val stAfter = inspectStatus()
                    if (!stAfter.geminiInstalled && code != 0) {
                        throw IllegalStateException("Pemasangan Gemini CLI berhenti (kode $code). Pastikan koneksi stabil dan HP 64-bit.")
                    }
                    onLog("Gemini CLI terpasang! Siap login dengan akun Google-mu.")
                }
            }
        }
    }

    private fun installUbuntuBaseRootfs(abi: String, onLog: (String) -> Unit) {
        val arch = if (abi.contains("x86_64")) "amd64" else "arm64"
        onLog("Mencari arsip Ubuntu 24.04 Base ($arch)...")
        val baseUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/"
        val sums = httpGetString("${baseUrl}SHA256SUMS")
        val regex = Regex("""ubuntu-base-24\.04[0-9.]*-base-$arch\.tar\.gz""")
        val filename = regex.find(sums)?.value
            ?: "ubuntu-base-24.04.2-base-$arch.tar.gz"
        val tarFile = File(tmpDir, filename)
        onLog("Mengunduh Linux Mini ($filename)...")
        downloadFile("$baseUrl$filename", tarFile) { pct ->
            onLog("Mengunduh Linux Mini Ubuntu 24.04... $pct%")
        }
        onLog("Mengekstrak Ubuntu 24.04 rootfs ke penyimpanan aplikasi...")
        rootfsDir.mkdirs()
        extractTarGz(tarFile, rootfsDir)
        tarFile.delete()

        exportAndroidCaCerts(onLog)
        File(rootfsDir, "etc").mkdirs()
        File(rootfsDir, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        File(rootfsDir, "tmp").mkdirs()
        File(rootfsDir, "root").mkdirs()
        File(rootfsDir, ".siap").writeText("ok\n")
        onLog("Linux Mini Ubuntu 24.04 siap dipakai!")
    }

    private fun ensureSupportScripts() {
        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        val xdg = File(binDir, "xdg-open")
        xdg.writeText(
            """
            #!/bin/sh
            if [ -n "$1" ]; then
              printf "%s\n" "$1" >> /tmp/codereel-open-url
            fi
            """.trimIndent() + "\n"
        )
        xdg.setExecutable(true, false)
    }

    private fun exportAndroidCaCerts(onLog: (String) -> Unit) {
        val outFile = File(rootfsDir, "etc/ssl/certs/ca-certificates.crt").apply { parentFile?.mkdirs() }
        val dirs = listOf(
            File("/apex/com.android.conscrypt/cacerts"),
            File("/system/etc/security/cacerts")
        )
        val certDir = dirs.firstOrNull { it.exists() && it.isDirectory }
        if (certDir == null) return
        var count = 0
        FileOutputStream(outFile).bufferedWriter().use { w ->
            certDir.listFiles()?.forEach { f ->
                if (f.isFile) {
                    val txt = runCatching { f.readText() }.getOrDefault("")
                    val idx = txt.indexOf("-----BEGIN CERTIFICATE-----")
                    val end = txt.indexOf("-----END CERTIFICATE-----")
                    if (idx >= 0 && end > idx) {
                        w.write(txt.substring(idx, end + "-----END CERTIFICATE-----".length))
                        w.newLine()
                        count++
                    }
                }
            }
        }
        onLog("Mengekspor $count sertifikat HTTPS Android ke Linux Mini...")
    }

    private fun buildProotProcess(shellCommand: String): ProcessBuilder {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val prootBin = File(nativeDir, "libproot.so")
        val loaderBin = File(nativeDir, "libproot-loader.so")
        File(rootfsDir, "tmp").mkdirs()
        File(rootfsDir, "root").mkdirs()

        val cmd = listOf(
            prootBin.absolutePath,
            "--link2symlink",
            "-0",
            "-r", rootfsDir.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${tmpDir.absolutePath}:/dev/shm",
            "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "PATH=/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "BROWSER=/usr/local/bin/xdg-open",
            "SSL_CERT_FILE=/etc/ssl/certs/ca-certificates.crt",
            "NODE_EXTRA_CA_CERTS=/etc/ssl/certs/ca-certificates.crt",
            "/bin/bash", "-lc", shellCommand
        )
        return ProcessBuilder(cmd).apply {
            directory(linuxRoot)
            redirectErrorStream(true)
            environment()["PROOT_TMP_DIR"] = tmpDir.absolutePath
            if (loaderBin.exists()) {
                environment()["PROOT_LOADER"] = loaderBin.absolutePath
            }
            environment()["PROOT_NO_SECCOMP"] = "1"
        }
    }

    private fun runProotCommand(shellCommand: String, onLine: (String) -> Unit): Int {
        val proc = buildProotProcess(shellCommand).start()
        BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
            var line = br.readLine()
            while (line != null) {
                onLine(stripAnsi(line))
                line = br.readLine()
            }
        }
        return proc.waitFor()
    }

    /**
     * Launches an interactive AI CLI session (`gemini` / `claude` / `codex`) inside PRoot,
     * streaming live output lines and watching `/tmp/codereel-open-url` to auto-open OAuth login
     * URLs in Chrome Custom Tabs!
     */
    suspend fun startInteractiveAgent(
        agentId: String,
        initialPrompt: String?,
        onLine: (String) -> Unit,
        onOpenUrl: (String) -> Unit,
        onExit: (Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        stopInteractiveAgent()
        ensureSupportScripts()
        openUrlFile.delete()

        val binaryCmd = when (agentId) {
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
            else -> {
                val bin = if (File(rootfsDir, "root/.local/bin/agy").exists()) "agy" else "gemini"
                if (!initialPrompt.isNullOrBlank()) "$bin ${shellQuote(initialPrompt)}" else bin
            }
        }

        val urlWatcher = Thread {
            var seenLines = 0
            while (activeProcess?.isAlive == true) {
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
                    Thread.sleep(350)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Throwable) {
                }
            }
        }

        runCatching {
            val proc = buildProotProcess(binaryCmd).start()
            activeProcess = proc
            activeStdin = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
            urlWatcher.start()

            val urlRegex = Regex("""https://[^\s"'<>]+""")
            BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                var line = br.readLine()
                while (line != null) {
                    val clean = stripAnsi(line)
                    onLine(clean)
                    // Also detect printed OAuth URLs (Google/Anthropic/OpenAI login links) automatically!
                    urlRegex.findAll(clean).forEach { m ->
                        val u = m.value.trimEnd('.', ',', ')', ']')
                        if (u.contains("accounts.google.com") || u.contains("claude.ai/oauth") || u.contains("auth.openai.com") || u.contains("login")) {
                            onOpenUrl(u)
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

    fun isAgentRunning(): Boolean = activeProcess?.isAlive == true

    /**
     * Executes a quick shell command in the app's sandboxed working directory (or inside PRoot Ubuntu if installed).
     */
    suspend fun runCommand(command: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return@withContext 0 to ""
        runCatching {
            val useProot = File(rootfsDir, ".siap").exists() &&
                File(context.applicationInfo.nativeLibraryDir, "libproot.so").exists()
            val pb = if (useProot && !trimmed.startsWith("cat codereel-mcp.env")) {
                buildProotProcess(trimmed)
            } else {
                ProcessBuilder("/system/bin/sh", "-c", trimmed)
                    .directory(linuxRoot)
                    .redirectErrorStream(true).apply {
                        environment()["HOME"] = linuxRoot.absolutePath
                        environment()["PROOT_BIN"] = File(context.applicationInfo.nativeLibraryDir, "libproot.so").absolutePath
                    }
            }
            val proc = pb.start()
            val out = BufferedReader(InputStreamReader(proc.inputStream)).readText()
            val code = proc.waitFor()
            code to stripAnsi(out)
        }.getOrElse { e ->
            -1 to "Gagal menjalankan perintah: ${e.message}"
        }
    }

    // ==================== HTTP & TAR.GZ HELPERS ====================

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

    private fun downloadFile(urlStr: String, dest: File, onPct: (Int) -> Unit) {
        var current = urlStr
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 25_000
                readTimeout = 60_000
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
            var copied = 0L
            var lastReported = -1
            conn.inputStream.use { inp ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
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
            return
        }
        throw IllegalStateException("Terlalu banyak redirect saat mengunduh $urlStr")
    }

    /**
     * Pure-Kotlin USTAR/PAX `.tar.gz` extractor supporting long paths, directories, symlinks, and executable bits.
     */
    private fun extractTarGz(tarGzFile: File, targetDir: File) {
        val canonicalRoot = targetDir.canonicalFile
        GZIPInputStream(BufferedInputStream(FileInputStream(tarGzFile), 64 * 1024)).use { gis ->
            val header = ByteArray(512)
            var nextLongName: String? = null
            var nextLongLink: String? = null
            var paxPath: String? = null
            var paxLink: String? = null

            while (readFully(gis, header) == 512) {
                if (header.all { it == 0.toByte() }) break
                val rawName = readCString(header, 0, 100)
                val prefix = readCString(header, 345, 155)
                val mode = parseOctal(header, 100, 8)
                val size = parseOctal(header, 124, 12)
                val typeFlag = header[156].toInt().toChar()
                val rawLink = readCString(header, 157, 100)

                val fullName = (paxPath ?: nextLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName)
                    .trimStart('/', '.')
                    .trimStart('/')
                val linkTarget = paxLink ?: nextLongLink ?: rawLink

                if (typeFlag == 'L') {
                    val data = readExactBytes(gis, size)
                    nextLongName = String(data, StandardCharsets.UTF_8).trimEnd('\u0000')
                    skipTarPadding(gis, size)
                    continue
                }
                if (typeFlag == 'K') {
                    val data = readExactBytes(gis, size)
                    nextLongLink = String(data, StandardCharsets.UTF_8).trimEnd('\u0000')
                    skipTarPadding(gis, size)
                    continue
                }
                if (typeFlag == 'x' || typeFlag == 'g') {
                    val data = String(readExactBytes(gis, size), StandardCharsets.UTF_8)
                    data.lines().forEach { line ->
                        val sp = line.indexOf(' ')
                        if (sp > 0) {
                            val kv = line.substring(sp + 1)
                            if (kv.startsWith("path=")) paxPath = kv.removePrefix("path=")
                            if (kv.startsWith("linkpath=")) paxLink = kv.removePrefix("linkpath=")
                        }
                    }
                    skipTarPadding(gis, size)
                    continue
                }

                nextLongName = null
                nextLongLink = null
                paxPath = null
                paxLink = null

                if (fullName.isEmpty() || fullName.contains("..")) {
                    skipBytesExact(gis, size)
                    skipTarPadding(gis, size)
                    continue
                }

                val outFile = File(canonicalRoot, fullName)
                if (!outFile.canonicalPath.startsWith(canonicalRoot.path)) {
                    skipBytesExact(gis, size)
                    skipTarPadding(gis, size)
                    continue
                }

                when (typeFlag) {
                    '5' -> outFile.mkdirs()
                    '2' -> {
                        outFile.parentFile?.mkdirs()
                        runCatching {
                            if (outFile.exists()) outFile.delete()
                            android.system.Os.symlink(linkTarget, outFile.absolutePath)
                        }
                    }
                    '1' -> {
                        outFile.parentFile?.mkdirs()
                        val target = File(canonicalRoot, linkTarget.trimStart('/', '.').trimStart('/'))
                        runCatching {
                            if (target.exists()) {
                                if (outFile.exists()) outFile.delete()
                                android.system.Os.link(target.absolutePath, outFile.absolutePath)
                            }
                        }
                    }
                    '0', '\u0000' -> {
                        outFile.parentFile?.mkdirs()
                        if (outFile.exists()) outFile.delete()
                        FileOutputStream(outFile).use { fos ->
                            var rem = size
                            val buf = ByteArray(16 * 1024)
                            while (rem > 0) {
                                val n = gis.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                                rem -= n
                            }
                        }
                        if ((mode and 0x49L) != 0L) {
                            outFile.setExecutable(true, false)
                        }
                    }
                    else -> skipBytesExact(gis, size)
                }
                skipTarPadding(gis, size)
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

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\"'\"'") + "'"

    private fun stripAnsi(s: String): String =
        s.replace(Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]"""), "")
            .replace("\r", "")
}
