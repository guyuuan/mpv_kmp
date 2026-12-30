package com.guyuuan.kmp.mpv.gradle

import com.guyuuan.kmp.mpv.download.NativeArchive
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class NativeArchiveTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun verifiesDownloadsBeforeCachingAndSupportsOfflineReuse() {
        val project = ProjectBuilder.builder().withProjectDir(temporary.newFolder()).build()
        val task = project.tasks.create("download", NativeArchive::class.java)
        task.asset.set("ios")
        assertEquals(64, task.checksum.get().length)
        val mirror = temporary.newFolder()
        task.baseUrl.set(mirror.toURI().toString())
        task.cacheRoot.set(temporary.newFolder())
        task.offline.set(false)
        val source = mirror.resolve("v${task.version.get()}/ios.zip")
        source.parentFile.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256").digest("valid".toByteArray())
        task.checksum.set(HexFormat.of().formatHex(digest))
        val output = task.archive.get().asFile

        source.writeText("corrupt")
        assertFailsWith<IOException> { task.download() }
        assertFalse(output.exists())
        source.writeText("valid")
        task.download()
        assertEquals("valid", output.readText())
        task.offline.set(true)
        source.delete()
        output.delete()
        task.download()
        assertEquals("valid", output.readText())
        task.cacheRoot.set(temporary.newFolder())
        output.delete()
        assertFailsWith<IOException> { task.download() }
    }
}
