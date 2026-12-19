package io.harnesscontrol.app.vault

import io.harnesscontrol.app.chat.Transfer
import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SftpAttributes
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SftpOpenFlag
import org.connectbot.sshlib.SftpResult
import org.connectbot.sshlib.SftpStatusCode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The .env writer against the real throwaway server (skipped without HC_TEST_*): file rights, backup, links, nothing executed.
 * Every folder is made by the test under the home folder and taken away again.
 */
class EnvWriterIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private var conn: SshConn? = null
    private lateinit var sftp: SftpClient
    private lateinit var home: String
    private val sfx = "hc-tresor-test-" + System.nanoTime() % 1_000_000
    private val dir get() = "$home/$sfx"
    private val created = mutableListOf<String>()
    private val fake = "FAKE-sk-ant-" + "Zq8".repeat(10) + "-NICHT-ECHT"

    @Before fun connect() = runBlocking {
        assumeTrue("no test server configured", host != null)
        conn = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true }).conn!!
        sftp = conn!!.sftp()!!
        home = Transfer.home(sftp)
        Transfer.makeDirs(sftp, dir)
        Unit
    }

    @After fun cleanUp() = runBlocking {
        if (conn == null) return@runBlocking
        // everything this test made, deepest first, with the file channel itself (no shell); on a connection of its own, a failed test may have broken the first
        conn?.close()
        val c = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true }).conn!!
        val s = c.sftp()!!
        suspend fun wipe(p: String) {
            val st = (s.lstat(p) as? SftpResult.Success)?.value ?: return
            if (((st.permissions ?: 0) and 0xF000) == 0x4000) {
                for (e in (s.listdir(p) as? SftpResult.Success)?.value.orEmpty()) if (e.filename != "." && e.filename != "..") wipe("$p/${e.filename}")
                s.rmdir(p)
            } else s.remove(p)
        }
        wipe(dir)
        c.close(); Unit
    }

    private suspend fun put(path: String, text: String, mode: Int = 0b110_100_100) {
        val h = (sftp.open(path, setOf(SftpOpenFlag.WRITE, SftpOpenFlag.CREATE, SftpOpenFlag.TRUNCATE), SftpAttributes(null, null, null, mode, null, null)) as SftpResult.Success).value
        val b = text.toByteArray(); var off = 0
        while (off < b.size) { val n = minOf(32 * 1024, b.size - off); sftp.write(h, off.toLong(), b.copyOfRange(off, off + n)); off += n }
        sftp.fsetstat(h, SftpAttributes(null, null, null, mode, null, null)); sftp.close(h)
    }

    private suspend fun get(path: String): String {
        val size = ((sftp.stat(path) as SftpResult.Success).value.size ?: 0).toInt()
        val h = (sftp.open(path, setOf(SftpOpenFlag.READ), SftpAttributes()) as SftpResult.Success).value
        val out = StringBuilder(); var off = 0L
        while (off < size) { val b = (sftp.read(h, off, 32768) as SftpResult.Success).value ?: break; if (b.isEmpty()) break; out.append(String(b, Charsets.UTF_8)); off += b.size }
        sftp.close(h); return out.toString()
    }

    private suspend fun mode(path: String) = ((sftp.lstat(path) as SftpResult.Success).value.permissions ?: 0) and 0x1FF
    private suspend fun names() = (sftp.listdir(dir) as SftpResult.Success).value.map { it.filename }.filter { it != "." && it != ".." }.sorted()
    private suspend fun fails(r: EnvFail, block: suspend () -> Unit) {
        try { block(); fail("expected $r") } catch (e: EnvWriteFailed) { assertEquals(r, e.reason); assertFalse("the message holds the value", e.message.orEmpty().contains(fake)) }
    }

    @Test fun aNewFileGetsRights600AndLeavesNothingBehind() = runBlocking {
        val r = EnvWriter(sftp).write("$dir/.env", "STRIPE_KEY", fake)
        assertEquals("$dir/.env", r.path); assertFalse(r.replaced)
        assertEquals("STRIPE_KEY=$fake\n", get("$dir/.env"))
        assertEquals(0b110_000_000, mode("$dir/.env"))
        assertEquals(listOf(".env"), names())
    }

    @Test fun anOldFileIsReplacedAndTheOldVersionKeptAs600() = runBlocking {
        put("$dir/.env", "# prod\nA=1\nSTRIPE_KEY=old\nB=2\n")
        val r = EnvWriter(sftp).write("$dir/.env", "STRIPE_KEY", fake)
        assertTrue(r.replaced); assertTrue(r.backedUp)
        assertEquals("# prod\nA=1\nSTRIPE_KEY=$fake\nB=2\n", get("$dir/.env"))
        assertEquals("# prod\nA=1\nSTRIPE_KEY=old\nB=2\n", get("$dir/.env.bak"))
        assertEquals(0b110_000_000, mode("$dir/.env")); assertEquals(0b110_000_000, mode("$dir/.env.bak"))
        assertEquals(listOf(".env", ".env.bak"), names())
    }

    @Test fun theBackupIsOnlyTheLastVersion() = runBlocking {
        put("$dir/.env", "A=1\n")
        val w = EnvWriter(sftp)
        w.write("$dir/.env", "B", "2"); w.write("$dir/.env", "C", "3")
        assertEquals("A=1\nB=2\n", get("$dir/.env.bak")); assertEquals("A=1\nB=2\nC=3\n", get("$dir/.env"))
    }

    @Test fun aLinkAsTargetIsRefusedAndNothingBehindItChanges() = runBlocking {
        put("$dir/elsewhere", "UNTOUCHED\n")
        assertTrue(sftp.symlink("$dir/.env", "$dir/elsewhere") is SftpResult.Success || sftp.symlink("$dir/elsewhere", "$dir/.env") is SftpResult.Success)
        val before = sftp.readlink("$dir/.env")
        assertTrue("no link made: $before", before is SftpResult.Success)
        fails(EnvFail.SYMLINK) { EnvWriter(sftp).write("$dir/.env", "K", fake) }
        assertEquals("UNTOUCHED\n", get("$dir/elsewhere"))
        assertTrue("still a link", sftp.readlink("$dir/.env") is SftpResult.Success)
        assertEquals(listOf(".env", "elsewhere"), names())
    }

    @Test fun aFolderThatIsALinkIsRefused() = runBlocking {
        Transfer.makeDirs(sftp, "$dir/real")
        sftp.symlink("$dir/lnk", "$dir/real").let { if (sftp.readlink("$dir/lnk") !is SftpResult.Success) sftp.symlink("$dir/real", "$dir/lnk") }
        assertTrue(sftp.readlink("$dir/lnk") is SftpResult.Success)
        fails(EnvFail.SYMLINK) { EnvWriter(sftp).write("$dir/lnk/.env", "K", fake) }
        assertEquals(emptyList<String>(), (sftp.listdir("$dir/real") as SftpResult.Success).value.map { it.filename }.filter { it != "." && it != ".." })
    }

    @Test fun aFolderAsTargetAndAMissingFolderAreRefused() = runBlocking {
        Transfer.makeDirs(sftp, "$dir/.env")
        fails(EnvFail.NOT_REGULAR) { EnvWriter(sftp).write("$dir/.env", "K", fake) }
        fails(EnvFail.NO_DIR) { EnvWriter(sftp).write("$dir/nope/.env", "K", fake) }
    }

    @Test fun onlyEnvFilesBadNamesAndBadValuesAreRefusedBeforeAnythingIsSent() = runBlocking {
        put("$dir/authorized_keys", "KEEP\n")
        val w = EnvWriter(sftp)
        fails(EnvFail.NOT_ENV_FILE) { w.write("$dir/authorized_keys", "K", fake) }
        fails(EnvFail.BAD_PATH) { w.write("$dir/../.env", "K", fake) }
        fails(EnvFail.BAD_NAME) { w.write("$dir/.env", "K=1\nX", fake) }
        fails(EnvFail.BAD_VALUE) { w.write("$dir/.env", "K", "a\nb") }
        assertEquals("KEEP\n", get("$dir/authorized_keys")); assertEquals(listOf("authorized_keys"), names())
    }

    @Test fun aHugeOrBinaryFileIsLeftAlone() = runBlocking {
        put("$dir/.env", "x".repeat(1_100_000))
        fails(EnvFail.TOO_BIG) { EnvWriter(sftp).write("$dir/.env", "K", fake) }
        val h = (sftp.open("$dir/.env", setOf(SftpOpenFlag.WRITE, SftpOpenFlag.TRUNCATE), SftpAttributes()) as SftpResult.Success).value
        sftp.write(h, 0, byteArrayOf(0x41, 0x3D, 0xFF.toByte(), 0xFE.toByte(), 0x0A)); sftp.close(h)
        fails(EnvFail.NOT_TEXT) { EnvWriter(sftp).write("$dir/.env", "K", fake) }
        assertEquals(5L, (sftp.stat("$dir/.env") as SftpResult.Success).value.size)
    }

    @Test fun shellSyntaxInTheValueArrivesAsPlainTextAndIsNeverExecuted() = runBlocking {
        val nasty = "\$(touch $dir/PWNED_ENV) `touch $dir/PWNED_TICK`; \"q\" 'x' \\ #h a b"
        EnvWriter(sftp).write("$dir/.env", "K", nasty)
        // read back the way a program would: the shell reads the file (the command holds no secret, only the path)
        val out = conn!!.exec("bash -c 'set -a; . \"$dir/.env\"; printf %s \"\$K\"'", 30_000)!!.output
        assertEquals(nasty, out)
        assertEquals(listOf(".env"), names())
    }

    @Test fun aValueWithLeadingDashesAndBackslashesAtTheEnd() = runBlocking {
        EnvWriter(sftp).write("$dir/.env", "K", "--rm -rf \\")
        assertEquals("--rm -rf \\", conn!!.exec("bash -c 'set -a; . \"$dir/.env\"; printf %s \"\$K\"'", 30_000)!!.output)
    }

    @Test fun aFailureWhileSwappingLeavesTheOldFileAndNoLeftovers() = runBlocking {
        put("$dir/.env", "A=1\n")
        val failing = object : SftpClient by sftp {
            override suspend fun rename(oldPath: String, newPath: String): SftpResult<Unit> =
                if (oldPath.endsWith(".tmp")) SftpResult.ServerError(SftpStatusCode.FAILURE, "boom") else sftp.rename(oldPath, newPath)
        }
        fails(EnvFail.SERVER) { EnvWriter(failing).write("$dir/.env", "K", fake) }
        assertEquals("A=1\n", get("$dir/.env")); assertEquals(listOf(".env"), names())
    }

    @Test fun theValueNeverShowsUpInWhatTheWriterReturnsOrSays() = runBlocking {
        val r = EnvWriter(sftp).write("$dir/.env", "K", fake)
        assertFalse(r.toString().contains(fake)); assertNotNull(r.path)
    }
}
