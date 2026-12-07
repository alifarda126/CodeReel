package com.codereel.app

import com.codereel.app.platform.AgentReleaseParsers
import com.codereel.app.platform.TarExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream

class ProotAndTarUnitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class RecordingFsOps(private val failHardlink: Boolean = true) : TarExtractor.FsOps {
        val symlinks = mutableMapOf<String, String>()
        val chmods = mutableMapOf<String, Int>()
        val removed = mutableListOf<String>()

        override fun symlink(target: String, linkPath: String) {
            symlinks[File(linkPath).name] = target
        }

        override fun hardlink(existingPath: String, newPath: String) {
            if (failHardlink) throw UnsupportedOperationException("Simulated Android F2FS hardlink restriction")
        }

        override fun chmod(path: String, mode: Int) {
            chmods[File(path).name] = mode
        }

        override fun remove(path: String) {
            removed.add(path)
        }
    }

    private fun writeTarEntry(
        out: ByteArrayOutputStream,
        name: String,
        typeFlag: Char,
        content: ByteArray = ByteArray(0),
        linkName: String = "",
        modeOctal: String = "0000755"
    ) {
        val header = ByteArray(512)
        fun putStr(off: Int, maxLen: Int, s: String) {
            val b = s.toByteArray(StandardCharsets.UTF_8)
            System.arraycopy(b, 0, header, off, minOf(b.size, maxLen))
        }
        putStr(0, 100, name)
        putStr(100, 8, modeOctal)
        putStr(108, 8, "0000000")
        putStr(116, 8, "0000000")
        putStr(124, 12, "%011o".format(content.size))
        putStr(136, 12, "00000000000")
        header[156] = typeFlag.code.toByte()
        putStr(157, 100, linkName)
        putStr(257, 6, "ustar\u0000")
        putStr(263, 2, "00")
        out.write(header)
        if (content.isNotEmpty()) {
            out.write(content)
            val pad = (512 - (content.size % 512)) % 512
            if (pad > 0) out.write(ByteArray(pad))
        }
    }

    @Test
    fun tarExtractorHandlesUbuntuUsrmergeSymlinksHardlinkFallbackAndBlocksTraversal() {
        val tarBytes = ByteArrayOutputStream()
        // Exact Ubuntu 24.04 Base layout: usrmerge symlinks, absolute symlink targets, real binary, hardlink, path traversal
        writeTarEntry(tarBytes, "./bin", '2', linkName = "usr/bin")
        writeTarEntry(tarBytes, "./lib", '2', linkName = "usr/lib")
        writeTarEntry(tarBytes, "./etc/mtab", '2', linkName = "/proc/self/mounts")
        writeTarEntry(tarBytes, "./usr/bin/", '5', modeOctal = "0000755")
        writeTarEntry(tarBytes, "./usr/bin/bash", '0', content = "#!/bin/sh\necho ok\n".toByteArray(), modeOctal = "0000755")
        writeTarEntry(tarBytes, "./usr/bin/rbash", '1', linkName = "./usr/bin/bash")
        writeTarEntry(tarBytes, "../../escape.txt", '0', content = "bad".toByteArray())
        tarBytes.write(ByteArray(1024)) // EOF blocks

        val gzFile = tmp.newFile("ubuntu-mini-test.tar.gz")
        GZIPOutputStream(gzFile.outputStream()).use { it.write(tarBytes.toByteArray()) }

        val dest = tmp.newFolder("rootfs")
        val fs = RecordingFsOps(failHardlink = true)
        val count = TarExtractor.extractTarGz(gzFile, dest, fs)

        assertTrue("Expected at least 5 entries extracted, got $count", count >= 5)
        assertEquals("usr/bin", fs.symlinks["bin"])
        assertEquals("usr/lib", fs.symlinks["lib"])
        assertEquals("/proc/self/mounts", fs.symlinks["mtab"])

        val bash = File(dest, "usr/bin/bash")
        assertTrue("usr/bin/bash must exist", bash.isFile)
        assertEquals("#!/bin/sh\necho ok\n", bash.readText())
        assertEquals(0x1ED, fs.chmods["bash"]) // 0755

        val rbash = File(dest, "usr/bin/rbash")
        assertTrue("Hardlink copy fallback must create usr/bin/rbash", rbash.isFile)
        assertEquals("#!/bin/sh\necho ok\n", rbash.readText())

        assertFalse("Path traversal must be blocked", File(dest.parentFile, "escape.txt").exists())
    }

    @Test
    fun tarExtractorSupportsGnuLongNameAndPaxHeaders() {
        val longRel = "usr/share/very-long-directory-name-for-testing-gnu-and-pax-headers-beyond-100-characters/nested/script.sh"
        val tarBytes = ByteArrayOutputStream()
        writeTarEntry(tarBytes, "././@LongLink", 'L', content = (longRel + "\u0000").toByteArray())
        writeTarEntry(tarBytes, longRel.take(99), '0', content = "echo long".toByteArray(), modeOctal = "0000755")
        tarBytes.write(ByteArray(1024))

        val dest = tmp.newFolder("rootfs-long")
        val fs = RecordingFsOps()
        TarExtractor.extractTarStream(ByteArrayInputStream(tarBytes.toByteArray()), dest, fs)

        val f = File(dest, longRel)
        assertTrue("GNU LongName file must be extracted", f.isFile)
        assertEquals("echo long", f.readText())
    }

    @Test
    fun ubuntu2404ParserPicksHighestPointRelease() {
        val sample = """
            7b2dced6dd56aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa *ubuntu-base-24.04.3-base-arm64.tar.gz
            04207713ece8bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb *ubuntu-base-24.04.4-base-arm64.tar.gz
            a91d5a930101cccccccccccccccccccccccccccccccccccccccccccccccccccc *ubuntu-base-24.04.5-base-arm64.tar.gz
            111111111111dddddddddddddddddddddddddddddddddddddddddddddddddddd *ubuntu-base-24.04.5-base-amd64.tar.gz
        """.trimIndent()
        val arm = AgentReleaseParsers.parseLatestUbuntu2404(sample, "arm64")
        assertNotNull(arm)
        assertEquals("ubuntu-base-24.04.5-base-arm64.tar.gz", arm!!.filename)
        assertEquals(5, arm.pointRelease)
        assertEquals("a91d5a930101cccccccccccccccccccccccccccccccccccccccccccccccccccc", arm.sha256)
    }

    @Test
    fun antigravityInstallScriptBaseUrlParserWorks() {
        val script = """
            #!/usr/bin/env bash
            DOWNLOAD_BASE_URL="https://antigravity-cli-auto-updater-974169037036.us-central1.run.app"
            echo "installing"
        """.trimIndent()
        assertEquals(
            "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app",
            AgentReleaseParsers.parseAntigravityBaseUrl(script)
        )
    }
}
