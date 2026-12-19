package io.harnesscontrol.app.changes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Real git on this machine, in a throwaway folder: the commands built by Git.kt are run with sh, in a repository whose folder and files have names full of shell
 * syntax. Everything happens below the temporary folder (home, repository, current folder of every process); nothing may appear outside it.
 */
class GitTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var home: File
    private lateinit var cwd: File
    private lateinit var repo: File

    @Before fun setUp() {
        assumeTrue("git is needed for this test", ProcessBuilder("git", "--version").redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 })
        home = tmp.newFolder("home"); cwd = tmp.newFolder("cwd")
        repo = File(tmp.newFolder("r"), "my repo \$(touch PWNED_ROOT); 'x'").also { it.mkdirs() }
        git("init", "-q", "-b", "main"); git("config", "user.name", "T"); git("config", "user.email", "t@example.org"); git("config", "commit.gpgsign", "false")
        write("tracked.txt", "one\ntwo\n"); write("other.txt", "alpha\n"); write("gone.txt", "bye\n"); write("old name.txt", "same content here\nline 2\nline 3\n")
        git("add", "-A"); git("commit", "-q", "-m", "first")
    }

    private fun env(pb: ProcessBuilder): ProcessBuilder { pb.environment().apply { put("HOME", home.absolutePath); put("GIT_CONFIG_GLOBAL", "/dev/null"); put("GIT_CONFIG_NOSYSTEM", "1"); put("GIT_AUTHOR_NAME", "T"); put("GIT_AUTHOR_EMAIL", "t@example.org"); put("GIT_COMMITTER_NAME", "T"); put("GIT_COMMITTER_EMAIL", "t@example.org") }; return pb }
    private fun git(vararg a: String): String = env(ProcessBuilder(listOf("git") + a).directory(repo).redirectErrorStream(true)).start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun sh(cmd: String): String = env(ProcessBuilder("sh", "-c", cmd).directory(cwd).redirectErrorStream(true)).start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun write(name: String, text: String) { File(repo, name).also { it.parentFile.mkdirs() }.writeText(text) }
    private val root get() = repo.canonicalPath
    private val nasty = "new \$(touch PWNED_FILE); x 'q' \"d\" `touch PWNED_TICK`.txt"

    private fun status(): GitStatus = parseStatus(sh(statusCommand(root)))!!
    private fun nothingElsewhere() { for (n in listOf("PWNED_ROOT", "PWNED_FILE", "PWNED_TICK", "PWNED_MSG")) { assertFalse(n, File(cwd, n).exists() || File(repo, n).exists() || File(tmp.root, n).exists() || File(home, n).exists()) } }

    @Test fun theRepositoryRootIsFoundFromAFolderInsideIt() {
        File(repo, "sub dir").mkdirs()
        assertEquals(root, parseRoot(sh(repoRootCommand(File(repo, "sub dir").canonicalPath))))
        assertNull(parseRoot(sh(repoRootCommand(tmp.newFolder("plain").canonicalPath)))); nothingElsewhere()
    }

    @Test fun statusListsEveryKindOfChangeWithNastyNamesIntact() {
        write("tracked.txt", "one\ntwo\nthree\n")                  // modified
        File(repo, "gone.txt").delete()                             // deleted
        write(nasty, "new file\n")                                  // untracked, nasty name
        write("added.txt", "a\n"); git("add", "added.txt")          // added
        git("mv", "old name.txt", "new name.txt")                   // renamed
        val s = status()
        assertEquals("main", s.branch)
        val by = s.files.associateBy { it.path }
        assertEquals(ChangeKind.MODIFIED, by.getValue("tracked.txt").kind); assertEquals(ChangeKind.DELETED, by.getValue("gone.txt").kind)
        assertEquals(ChangeKind.UNTRACKED, by.getValue(nasty).kind); assertEquals(ChangeKind.ADDED, by.getValue("added.txt").kind)
        val r = by.getValue("new name.txt"); assertEquals(ChangeKind.RENAMED, r.kind); assertEquals("old name.txt", r.orig); assertEquals(listOf("new name.txt", "old name.txt"), r.paths)
        assertFalse("the old name of a rename is not a separate entry", by.containsKey("old name.txt")); nothingElsewhere()
    }

    @Test fun aCleanRepositoryHasNoFilesAndNotARepositoryIsNull() {
        assertEquals(0, status().files.size); assertNull(parseStatus("fatal: not a git repository")); assertNull(parseStatus(""))
    }

    @Test fun theDiffOfATrackedFileShowsItsChangeAndOfAnUntrackedFileItsContent() {
        write("tracked.txt", "one\nTWO CHANGED\n"); write(nasty, "brand new line\n")
        val d1 = parseDiff(sh(diffCommand(root, FileChange("tracked.txt", ' ', 'M'))))
        assertTrue(d1.text, d1.text.contains("-two") && d1.text.contains("+TWO CHANGED")); assertFalse(d1.truncated)
        val d2 = parseDiff(sh(diffCommand(root, FileChange(nasty, '?', '?'))))
        assertTrue(d2.text, d2.text.contains("+brand new line")); nothingElsewhere()
    }

    @Test fun stagedAndUnstagedChangesBothShowAndABigDiffIsCut() {
        write("tracked.txt", "one\nstaged line\n"); git("add", "tracked.txt"); write("tracked.txt", "one\nstaged line\nunstaged line\n")
        val d = sh(diffCommand(root, FileChange("tracked.txt", 'M', 'M')))
        assertTrue(d.contains("+staged line") && d.contains("+unstaged line"))
        write("big.txt", "x".repeat(10) + "\n" + "line\n".repeat(30_000))
        val big = parseDiff(sh(diffCommand(root, FileChange("big.txt", '?', '?'))))
        assertTrue(big.truncated); assertEquals(DIFF_LIMIT, big.text.length)
    }

    @Test fun commitTakesOnlyTheChosenFilesAndTheMessageArrivesAsTyped() {
        write("tracked.txt", "one\nchanged\n"); write(nasty, "n\n"); write("other.txt", "alpha\nbeta\n")
        val msg = "Fix \$(touch PWNED_MSG); `touch PWNED_MSG` 'quoted' \"double\"\n\nSecond paragraph with \\ backslash and ünïcödé"
        val files = status().files.filter { it.path == "tracked.txt" || it.path == nasty }
        val out = sh(commitCommand(root, files, msg))
        assertTrue(out, committed(out))
        assertEquals(msg, git("log", "-1", "--format=%B").trimEnd())
        assertEquals(setOf("tracked.txt", nasty), git("show", "--name-only", "--format=", "-z", "HEAD").split('\u0000').filter { it.isNotBlank() }.map { it.trim('\n') }.toSet())
        assertEquals(listOf("other.txt"), status().files.map { it.path }) // the file that was not chosen is still waiting
        nothingElsewhere()
    }

    @Test fun otherStagedChangesStayStagedAndANothingToCommitIsToldNotInvented() {
        write("other.txt", "alpha\nbeta\n"); git("add", "other.txt"); write("tracked.txt", "one\nx\n")
        assertTrue(committed(sh(commitCommand(root, listOf(FileChange("tracked.txt", ' ', 'M')), "only tracked"))))
        assertEquals("M ", status().files.single { it.path == "other.txt" }.let { "${it.index}${it.work}" })
        val again = sh(commitCommand(root, listOf(FileChange("tracked.txt", ' ', 'M')), "again"))
        assertFalse(committed(again)); assertTrue(gitMessage(again).isNotEmpty())
    }

    @Test fun aRenameIsCommittedWithBothNamesSoNothingIsLeftHalfDone() {
        git("mv", "old name.txt", "new name.txt")
        assertTrue(committed(sh(commitCommand(root, status().files, "rename"))))
        assertEquals(0, status().files.size)
    }

    @Test fun aStagedDeletionAndAnUnstagedOneAreCommitted() {
        git("rm", "-q", "gone.txt"); File(repo, "other.txt").delete()
        assertTrue(committed(sh(commitCommand(root, status().files, "deletions")))); assertEquals(0, status().files.size)
    }

    @Test fun badMessagesAndEmptyListsAreRefusedBeforeAnythingRuns() {
        for (m in listOf("", "   \n", "a\u0000b")) try { commitCommand(root, listOf(FileChange("x", ' ', 'M')), m); assertTrue("accepted <$m>", false) } catch (_: IllegalArgumentException) { }
        try { commitCommand(root, emptyList(), "msg"); assertTrue(false) } catch (_: IllegalArgumentException) { }
        assertNull(cleanMessage("")); assertEquals("x", cleanMessage("  x \n"))
    }

    @Test fun discardRestoresAFileRemovesAnUntrackedOneAndUndoesAnAddedOne() {
        write("tracked.txt", "damaged\n"); write(nasty, "junk\n"); write("added.txt", "a\n"); git("add", "added.txt"); File(repo, "gone.txt").delete()
        for (c in status().files) { val out = sh(discardCommand(root, c)!!); assertTrue(c.path + ": " + out, discarded(out)) }
        assertEquals("one\ntwo\n", File(repo, "tracked.txt").readText()); assertTrue(File(repo, "gone.txt").exists())
        assertFalse(File(repo, nasty).exists()); assertFalse(File(repo, "added.txt").exists()); assertEquals(0, status().files.size); nothingElsewhere()
    }

    @Test fun discardTouchesOnlyTheNamedFile() {
        write("tracked.txt", "a\n"); write("other.txt", "b\n"); write("junk1.txt", "1"); write("junk2.txt", "2")
        val s = status()
        sh(discardCommand(root, s.files.first { it.path == "tracked.txt" })!!); sh(discardCommand(root, s.files.first { it.path == "junk1.txt" })!!)
        assertEquals("b\n", File(repo, "other.txt").readText()); assertTrue(File(repo, "junk2.txt").exists()); assertFalse(File(repo, "junk1.txt").exists())
    }

    @Test fun renamesAndConflictsAreNotDiscardedForTheUser() {
        assertNull(discardCommand(root, FileChange("n", 'R', ' ', "o"))); assertNull(discardCommand(root, FileChange("n", 'U', 'U'))); assertNull(discardCommand(root, FileChange("n", 'A', 'A')))
    }

    @Test fun nothingHereCanPushAndEveryCommandRunsInPlainSh() {
        val f = FileChange("a", ' ', 'M')
        for (c in listOf(repoRootCommand("/x"), statusCommand("/x"), diffCommand("/x", f), commitCommand("/x", listOf(f), "m"), discardCommand("/x", f)!!)) { assertFalse(c, c.contains("push")); assertTrue(c.startsWith("sh -c ")) }
    }

    @Test fun diffLinesAreClassifiedForColouring() {
        assertEquals(listOf(LineKind.META, LineKind.META, LineKind.HUNK, LineKind.REMOVE, LineKind.ADD, LineKind.CONTEXT), listOf("diff --git a/x b/x", "+++ b/x", "@@ -1 +1 @@", "-old", "+new", " same").map(::lineKind))
    }

    @Test fun aRenamedFilesOldNameIsNeverReadAsAnEntryEvenIfItLooksLikeOne() {
        val out = "## main\u0000R  new.txt\u0000ab cdef.txt\u0000 M c.txt\u0000"
        assertEquals(listOf("new.txt", "c.txt"), parseStatus(out)!!.files.map { it.path })
    }

    @Test fun filesInsideAnUntrackedFolderAreListedOneByOne() {
        write("newdir/a.txt", "1"); write("newdir/b.txt", "2")
        assertEquals(listOf("newdir/a.txt", "newdir/b.txt"), status().files.map { it.path })
    }

    @Test fun discardCommandsNeverNameARecursiveFlag() {
        val c = listOf(discardCommand(root, FileChange("u", '?', '?'))!!, discardCommand(root, FileChange("a", 'A', ' '))!!, discardCommand(root, FileChange("m", ' ', 'M'))!!)
        for (x in c) { assertFalse(x, x.contains("-fd") || x.contains("-rf") || x.contains(" -d ") || x.contains(" -r ")) }
    }

    @Test fun programsNamedInTheRepositorysConfigurationAreNotRun() {
        val marker = File(tmp.root, "EXT_RAN"); val script = File(tmp.root, "ext.sh").apply { writeText("#!/bin/sh\ntouch '${marker.absolutePath}'\n"); setExecutable(true) }
        write("tracked.txt", "one\nchanged\n"); git("add", "tracked.txt"); write("tracked.txt", "one\nchanged\nmore\n"); write(".gitattributes", "*.txt diff=x\n")
        git("config", "diff.external", script.absolutePath); git("config", "diff.x.textconv", script.absolutePath)
        sh(diffCommand(root, FileChange("tracked.txt", 'M', 'M'))); assertFalse("external diff or textconv ran", marker.exists())
        git("config", "core.fsmonitor", script.absolutePath) // last: every later git call of the test itself would run it
        sh(statusCommand(root)); assertFalse("fsmonitor ran", marker.exists())
    }

    @Test fun theStatusOutputOfAFileNameWithANewlineIsOneEntry() {
        val out = "## main\u0000?? a\nb.txt\u0000 M c.txt\u0000"
        assertEquals(listOf("a\nb.txt", "c.txt"), parseStatus(out)!!.files.map { it.path })
    }
}
