package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/** Runs the real command with /bin/sh in a temporary HOME: no mocks, the same text that goes to the server. */
class AuthorizedKeysTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBExample+/= harness-control-phone"

    private fun run(home: File, line: String = key): Int {
        val p = ProcessBuilder("sh", "-c", AuthorizedKeys.command(line)).redirectErrorStream(true)
        p.environment()["HOME"] = home.absolutePath
        val proc = p.start()
        proc.inputStream.readBytes()
        return proc.waitFor()
    }

    private fun perms(f: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
    private fun file(home: File) = File(home, ".ssh/authorized_keys")

    @Test fun createsTheFolderAndFileWithTightRights() {
        val home = tmp.newFolder()
        assertEquals(0, run(home))
        assertEquals(listOf(key), file(home).readLines())
        assertEquals("rwx------", perms(File(home, ".ssh"))) // 700
        assertEquals("rw-------", perms(file(home))) // 600
    }

    @Test fun runningItTwiceDoesNotDuplicate() {
        val home = tmp.newFolder()
        run(home); run(home)
        assertEquals(1, file(home).readLines().count { it == key })
    }

    @Test fun theSameKeyWithAnotherCommentCountsAsPresent() {
        val home = tmp.newFolder()
        run(home)
        assertEquals(0, run(home, key.substringBeforeLast(' ') + " renamed-phone"))
        assertEquals(1, file(home).readLines().size)
    }

    @Test fun keepsExistingKeysAndRepairsAMissingFinalNewline() {
        val home = tmp.newFolder()
        File(home, ".ssh").mkdirs()
        file(home).writeText("ssh-ed25519 AAAAexisting me@laptop") // no newline at the end
        assertEquals(0, run(home))
        assertEquals(listOf("ssh-ed25519 AAAAexisting me@laptop", key), file(home).readLines())
    }

    @Test fun looseRightsOnAnExistingFolderAreTightened() {
        val home = tmp.newFolder()
        val ssh = File(home, ".ssh").apply { mkdirs() }
        Files.setPosixFilePermissions(ssh.toPath(), PosixFilePermissions.fromString("rwxrwxrwx"))
        file(home).writeText("")
        Files.setPosixFilePermissions(file(home).toPath(), PosixFilePermissions.fromString("rw-rw-rw-"))
        run(home)
        assertEquals("rwx------", perms(ssh))
        assertEquals("rw-------", perms(file(home)))
    }

    @Test fun aLineThatIsNotAPublicKeyIsRefusedBeforeItReachesAShell() {
        for (bad in listOf("", "rm -rf /", "$key'; touch /tmp/pwn; '", "ssh-rsa AAAA\nssh-rsa BBBB", "ecdsa-sha2-nistp256 AAAA c;d")) {
            assertThrows(IllegalArgumentException::class.java) { AuthorizedKeys.command(bad) }
        }
    }

    @Test fun theCommentIsKeptOutOfTheDuplicateCheck() {
        assertTrue(AuthorizedKeys.command(key).contains("grep -qF -- 'ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBExample+/='"))
    }
}
