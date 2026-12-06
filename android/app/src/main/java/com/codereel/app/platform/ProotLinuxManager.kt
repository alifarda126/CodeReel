package com.codereel.app.platform

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

data class ProotEnvironmentStatus(
    val prootBinaryPresent: Boolean,
    val prootPath: String,
    val rootfsReady: Boolean,
    val mcpBridgeConfigured: Boolean,
    val abi: String
)

/**
 * Manages the PRoot Linux Mini environment & interactive terminal command runner,
 * wiring `/usr/local/bin/hf-mcp` directly to Rust's local `127.0.0.1` MCP TCP server.
 */
class ProotLinuxManager(private val context: Context) {
    private val linuxRoot: File = File(context.filesDir, "linux-mini").apply { mkdirs() }
    private val rootfsDir: File = File(linuxRoot, "rootfs")

    fun inspectStatus(): ProotEnvironmentStatus {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val prootBin = File(nativeDir, "libproot.so")
        val readyMarker = File(rootfsDir, ".siap")
        val mcpCred = File(linuxRoot, "codereel-mcp.env")
        return ProotEnvironmentStatus(
            prootBinaryPresent = prootBin.exists(),
            prootPath = prootBin.absolutePath,
            rootfsReady = readyMarker.exists(),
            mcpBridgeConfigured = mcpCred.exists(),
            abi = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        )
    }

    /**
     * Writes the local Rust MCP server port + auth token and helper bridge script (`hf-mcp`)
     * so Claude Code, Codex CLI, or Gemini CLI inside PRoot Ubuntu can invoke HypeFrame video tools.
     */
    fun writeMcpBridgeFiles(port: Int, token: String): File {
        val envFile = File(linuxRoot, "codereel-mcp.env")
        envFile.writeText("$port $token\n")

        val binDir = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
        val bridgeScript = File(binDir, "codereel-mcp")
        bridgeScript.writeText(
            """
            #!/bin/bash
            # Jembatan MCP Lokal: CLI AI (PRoot) <-> CodeReel Rust LocalMcpServer (127.0.0.1)
            read -r PORT TOKEN < /root/.codereel-mcp || { echo "MCP lokal belum aktif" >&2; exit 1; }
            exec 3<>/dev/tcp/127.0.0.1/"${'$'}PORT"
            printf "AUTH %s\n" "${'$'}TOKEN" >&3
            cat <&3 &
            cat >&3
            """.trimIndent() + "\n"
        )
        bridgeScript.setExecutable(true)
        return envFile
    }

    /**
     * Executes a shell command in the app's sandboxed working directory (or PRoot when Ubuntu rootfs is installed)
     * and returns captured output lines for the Compose Terminal UI.
     */
    suspend fun runCommand(command: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return@withContext 0 to ""
        runCatching {
            val pb = ProcessBuilder("/system/bin/sh", "-c", trimmed)
                .directory(linuxRoot)
                .redirectErrorStream(true)
            pb.environment()["HOME"] = linuxRoot.absolutePath
            pb.environment()["PROOT_BIN"] = File(context.applicationInfo.nativeLibraryDir, "libproot.so").absolutePath
            val proc = pb.start()
            val out = BufferedReader(InputStreamReader(proc.inputStream)).readText()
            val code = proc.waitFor()
            code to out
        }.getOrElse { e ->
            -1 to "Gagal menjalankan perintah: ${e.message}"
        }
    }
}
