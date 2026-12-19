package io.harnesscontrol.app.changes

import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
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
 * . Parsing and the picture-to-answer rule are plain; the commands run with real git and sh in a repository below a temporary folder (whose name is full of shell syntax).
 * The turn commits are made here the way the channel service makes them (server/hcchannel/snapshot.py): own index copy, commit = end state, parent = start state.
 */
class TurnDiffTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var home: File
    private lateinit var cwd: File
    private lateinit var repo: File
    private val session = "my chat.1"
    private val ref = turnRefSession(session)

    @Before fun setUp() {
        assumeTrue("git is needed for this test", ProcessBuilder("git", "--version").redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 })
        home = tmp.newFolder("home"); cwd = tmp.newFolder("cwd")
        repo = File(tmp.newFolder("r"), "my repo \$(touch PWNED_ROOT); 'x'").also { it.mkdirs() }
        git("init", "-q", "-b", "main"); git("config", "user.name", "T"); git("config", "user.email", "t@example.org"); git("config", "commit.gpgsign", "false")
        write("tracked.txt", "one\ntwo\n"); write("other.txt", "alpha\n"); write("gone.txt", "bye\n")
        git("add", "-A"); git("commit", "-q", "-m", "first")
    }

    private fun env(pb: ProcessBuilder): ProcessBuilder { pb.environment().apply { put("HOME", home.absolutePath); put("GIT_CONFIG_GLOBAL", "/dev/null"); put("GIT_CONFIG_NOSYSTEM", "1"); put("GIT_AUTHOR_NAME", "T"); put("GIT_AUTHOR_EMAIL", "t@example.org"); put("GIT_COMMITTER_NAME", "T"); put("GIT_COMMITTER_EMAIL", "t@example.org") }; return pb }
    private fun git(vararg a: String, index: File? = null): String = env(ProcessBuilder(listOf("git") + a).directory(repo).redirectErrorStream(true)).also { pb -> index?.let { pb.environment()["GIT_INDEX_FILE"] = it.absolutePath } }.start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun sh(cmd: String): String = env(ProcessBuilder("sh", "-c", cmd).directory(cwd).redirectErrorStream(true)).start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun write(name: String, text: String) { File(repo, name).also { it.parentFile.mkdirs() }.writeText(text) }
    private val root get() = repo.canonicalPath

    /** The state of the folder now as a commit (like the service: a copy of the index, add -A, write-tree, commit-tree). */
    private fun snapshot(parent: String? = null, subject: String = "hc-turn-start"): String {
        val idx = File(tmp.root, "snap-index-" + System.nanoTime())
        File(repo, ".git/index").takeIf { it.exists() }?.copyTo(idx)
        git("add", "-A", "--", ".", index = idx)
        val tree = git("write-tree", index = idx).trim()
        return git(*(listOf("commit-tree", tree, "-m", subject) + (if (parent != null) listOf("-p", parent) else emptyList())).toTypedArray()).trim()
    }

    /** One turn: [edit] runs between the start and the end snapshot; the ref gets number [n]. */
    private fun turn(n: Int, start: Double, end: Double, edit: () -> Unit) {
        val s = snapshot(); edit()
        val files = git("diff", "--numstat", "--no-renames", s, snapshot(s)).lines().filter { it.isNotBlank() }
        val e = snapshot(s, "hc-turn n=$n start=$start end=$end files=${files.size} added=${files.sumOf { it.split('\t')[0].toIntOrNull() ?: 0 }} removed=${files.sumOf { it.split('\t')[1].toIntOrNull() ?: 0 }}")
        git("update-ref", "refs/hc/turns/$ref/$n", e)
    }

    private fun userState(): List<String> = listOf(git("rev-parse", "HEAD"), git("symbolic-ref", "HEAD"), git("ls-files", "--stage"), git("stash", "list"), git("for-each-ref", "--format=%(refname) %(objectname)", "refs/heads", "refs/tags"))
    private fun nothingElsewhere() { for (n in listOf("PWNED_ROOT", "PWNED_FILE", "PWNED_TICK")) assertFalse(n, File(cwd, n).exists() || File(repo, n).exists() || File(tmp.root, n).exists() || File(home, n).exists()) }

    // ---- reading what the service wrote
    @Test fun theTurnsAreReadFromTheRefSubjectsAndOtherRefsAreSkipped() {
        val out = "2\thc-turn n=2 start=0.000 end=20.500 files=1 added=3 removed=0\n1\thc-turn n=1 start=5.250 end=10.500 files=4 added=10 removed=7\n" +
            "undo-1\thc-turn n=1 start=1 end=2 files=1 added=0 removed=0\n3\tsomething else\n4\thc-turn n=4 start=1 files=1\n\nx"
        assertEquals(listOf(Turn(1, 5.25, 10.5, 4, 10, 7), Turn(2, 0.0, 20.5, 1, 3, 0)), parseTurns(out))
    }

    @Test fun theSessionNameBecomesTheSameRefNameAsInTheService() {
        assertEquals("a_b____c_lock", turnRefSession("a b/../c.lock")); assertEquals("plain-name_1", turnRefSession("plain-name_1")); assertEquals("_", turnRefSession(""))
    }

    // ---- which bubble gets the chip
    private fun said(id: String, ts: Double, who: Sender = Sender.ASSISTANT) = TextItem(id, ts, who, "t")
    private val two = listOf(Turn(1, 100.0, 110.0, 2, 5, 1), Turn(2, 200.0, 210.0, 1, 1, 1))

    @Test fun onlyTheLastTextOfTheAssistantInATurnCarriesTheChip() {
        val items = listOf(said("u1", 99.0, Sender.USER), said("a1", 103.0), said("a2", 109.0), said("u2", 150.0, Sender.USER), said("a3", 205.0))
        assertNull(chipTurn(items, 0, two)); assertNull(chipTurn(items, 1, two))
        assertEquals(1, chipTurn(items, 2, two)?.n); assertNull(chipTurn(items, 3, two)); assertEquals(2, chipTurn(items, 4, two)?.n)
    }

    @Test fun aBubbleOutsideEveryTurnOrOfATurnWithoutChangesGetsNoChip() {
        val items = listOf(said("a0", 50.0), said("a1", 150.0), said("a2", 300.0), said("a3", 0.0))
        for (i in items.indices) assertNull(chipTurn(items, i, two))
        assertNull(chipTurn(listOf(said("a", 105.0)), 0, listOf(Turn(1, 100.0, 110.0, 0, 0, 0))))
    }

    @Test fun aReplyJustAfterTheSnapshotStillBelongsToTheTurn_aFileOfTheAssistantDoesNotTakeTheChip() {
        val file = TextItem("f:1", 111.0, Sender.ASSISTANT, "x.png", io.harnesscontrol.app.chat.Attachment("x.png", "", 5, io.harnesscontrol.app.chat.Way.DOWN, "id"))
        val items = listOf(said("a1", 105.0), file, said("a2", 112.0))
        assertNull(chipTurn(items, 0, two)); assertNull(chipTurn(items, 1, two)); assertEquals(1, chipTurn(items, 2, two)?.n)
        assertEquals(1, chipTurn(items.take(2), 0, two)?.n)
    }

    @Test fun aTurnWithoutKnownStartBeginsWhenTheTurnBeforeEnded() {
        val t = listOf(Turn(1, 100.0, 110.0, 1, 1, 0), Turn(2, 0.0, 210.0, 1, 1, 0))
        assertEquals(2, turnAt(t, 150.0)?.n); assertEquals(1, turnAt(t, 105.0)?.n); assertEquals(2, turnAt(listOf(Turn(2, 0.0, 210.0, 1, 1, 0)), 50.0)?.n); assertNull(turnAt(t, 0.0))
    }

    // ---- the commands, with real git
    @Test fun theTurnsAreListedFromTheRepositoryAndTheDiffShowsExactlyThatTurn() {
        turn(1, 10.0, 20.0) { write("tracked.txt", "one\ntwo\nthree\n"); write("new file \$(touch PWNED_FILE).txt", "n\n"); File(repo, "gone.txt").delete() }
        write("later.txt", "user, after the turn\n")
        turn(2, 30.0, 40.0) { write("other.txt", "alpha\nbeta\n") }
        val turns = parseTurns(sh(turnsCommand(root, session)))
        assertEquals(listOf(1, 2), turns.map { it.n }); assertEquals(Turn(1, 10.0, 20.0, 3, 2, 1), turns[0]); assertEquals(Turn(2, 30.0, 40.0, 1, 1, 0), turns[1])
        val d1 = parseTurnDiff(sh(turnDiffCommand(root, session, 1)))
        assertFalse(d1.truncated); assertTrue(d1.text.contains("+three")); assertTrue(d1.text.contains("-bye")); assertFalse(d1.text.contains("beta")); assertFalse(d1.text.contains("later.txt")); assertFalse(d1.text.contains("\u001b"))
        assertEquals(setOf(TurnFile('M', "tracked.txt"), TurnFile('D', "gone.txt"), TurnFile('A', "new file \$(touch PWNED_FILE).txt")), parseTurnFiles(sh(turnFilesCommand(root, session, 1))).toSet())
        nothingElsewhere()
    }

    @Test fun aHugeDifferenceIsCutAndSaidSo() {
        turn(1, 1.0, 2.0) { write("big.txt", ("y".repeat(99) + "\n").repeat(TURN_DIFF_LIMIT / 100 + 50)) }
        val d = parseTurnDiff(sh(turnDiffCommand(root, session, 1)))
        assertTrue(d.truncated); assertEquals(TURN_DIFF_LIMIT, d.text.length)
        assertEquals("the server never sends more than the limit (+1 to see the overflow)", TURN_DIFF_LIMIT + 1, sh(turnDiffCommand(root, session, 1)).length)
    }

    @Test fun resetPutsTheFilesOfTheTurnBackAndLeavesCommitsBranchIndexAndNewFilesAlone() {
        val nasty = "star * [x] \$(touch PWNED_TICK) 'q' \"d\".txt"
        write(nasty, "before\n"); git("add", "-A"); git("commit", "-q", "-m", "second")
        write("user-staged.txt", "staged by the user\n"); git("add", "user-staged.txt")
        turn(1, 10.0, 20.0) { write("tracked.txt", "CHANGED\n"); write(nasty, "changed nasty\n"); File(repo, "gone.txt").delete(); write("fresh.txt", "new in the turn\n") }
        git("add", "tracked.txt")                                   // the user staged the file the turn changed: a reset must leave the index alone
        val before = userState()
        val files = parseTurnFiles(sh(turnFilesCommand(root, session, 1)))
        val out = sh(resetCommand(root, session, 1, files, removeNew = false)!!)
        assertTrue(out, resetDone(out))
        assertEquals("one\ntwo\n", File(repo, "tracked.txt").readText()); assertEquals("before\n", File(repo, nasty).readText()); assertEquals("bye\n", File(repo, "gone.txt").readText())
        assertTrue("new file stays without the wish", File(repo, "fresh.txt").exists())
        assertEquals("history, branch, index and stash as before", before, userState())
        assertNotNull("the changes it threw away are kept", git("rev-parse", "--verify", "-q", "refs/hc/turns/$ref/undo-1").trim().takeIf { it.isNotEmpty() })
        assertTrue(git("show", "refs/hc/turns/$ref/undo-1:tracked.txt").contains("CHANGED"))
        assertEquals("staged by the user\n", File(repo, "user-staged.txt").readText()); nothingElsewhere()
    }

    @Test fun newFilesGoOnlyOnWishAndAnotherFilesStayAndAPathOutsideTheRepositoryIsNeverRemoved() {
        turn(1, 10.0, 20.0) { write("fresh.txt", "new\n"); write("sub dir/fresh 2.txt", "new\n"); write("tracked.txt", "CHANGED\n") }
        val files = parseTurnFiles(sh(turnFilesCommand(root, session, 1)))
        assertEquals(setOf("fresh.txt", "sub dir/fresh 2.txt"), files.filter { it.isNew }.map { it.path }.toSet())
        assertTrue(resetDone(sh(resetCommand(root, session, 1, files, removeNew = true)!!)))
        assertFalse(File(repo, "fresh.txt").exists()); assertFalse(File(repo, "sub dir/fresh 2.txt").exists()); assertEquals("one\ntwo\n", File(repo, "tracked.txt").readText()); assertTrue(File(repo, "other.txt").exists())
        val outside = File(tmp.root, "outside.txt").also { it.writeText("keep") }
        for (bad in listOf("../outside.txt", "/" + outside.absolutePath, "a/../../outside.txt", "")) assertNull(bad, resetCommand(root, session, 1, listOf(TurnFile('A', bad)), removeNew = true))
        assertTrue(outside.exists())
    }

    @Test fun aFileNameWithGlobCharactersNamesOnlyThatFile() {
        write("g*.txt", "star\n"); write("gx.txt", "x\n"); git("add", "-A"); git("commit", "-q", "-m", "globs")
        turn(1, 10.0, 20.0) { write("g*.txt", "changed by the turn\n") }
        write("gx.txt", "changed by the user, not part of the turn\n")
        val files = parseTurnFiles(sh(turnFilesCommand(root, session, 1)))
        assertEquals(listOf(TurnFile('M', "g*.txt")), files)
        assertTrue(resetDone(sh(resetCommand(root, session, 1, files, removeNew = false)!!)))
        assertEquals("star\n", File(repo, "g*.txt").readText()); assertEquals("changed by the user, not part of the turn\n", File(repo, "gx.txt").readText())
    }

    @Test fun nothingToDoGivesNoCommand() {
        assertNull(resetCommand(root, session, 1, emptyList(), true)); assertNull(resetCommand(root, session, 1, listOf(TurnFile('A', "x.txt")), false))
    }

    @Test fun aFailingRestoreSaysFailedAndRemovesNothing() {
        turn(1, 10.0, 20.0) { write("fresh.txt", "new\n"); write("tracked.txt", "CHANGED\n") }
        git("update-ref", "-d", "refs/hc/turns/$ref/1")
        val out = sh(resetCommand(root, session, 1, listOf(TurnFile('M', "tracked.txt"), TurnFile('A', "fresh.txt")), removeNew = true)!!)
        assertFalse(out, resetDone(out)); assertTrue(File(repo, "fresh.txt").exists()); assertEquals("CHANGED\n", File(repo, "tracked.txt").readText())
    }

    @Test fun aFileListThatIsNotWhatGitSaysShowsNothing() {
        assertEquals(emptyList<TurnFile>(), parseTurnFiles("fatal: bad revision\u0000")); assertEquals(emptyList<TurnFile>(), parseTurnFiles("X\u0000a.txt\u0000"))
        assertEquals(listOf(TurnFile('M', "a b.txt")), parseTurnFiles("M\u0000a b.txt\u0000"))
    }

    @Test fun everyTextOfTheTurnViewExistsInBothLanguages() {
        val res = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/res").exists() }.resolve("src/main/res")
        fun names(dir: String) = Regex("""<string name="([^"]+)"""").findAll(File(res, "$dir/strings_t1b.xml").readText()).map { it.groupValues[1] }.toSet()
        assertTrue(names("values").size > 10); assertEquals(names("values"), names("values-de"))
    }
}
