package io.harnesscontrol.app.changes

import io.harnesscontrol.app.sessions.HARNESSES
import io.harnesscontrol.app.sessions.StartOptions
import io.harnesscontrol.app.sessions.agentWords
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** own working copy (git worktree) per session. Real git in a throwaway folder; the repository has a name full of shell syntax. */
class WorktreeTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var home: File
    private lateinit var cwd: File
    private lateinit var repo: File

    @Before fun setUp() {
        assumeTrue("git is needed for this test", ProcessBuilder("git", "--version").redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 })
        home = tmp.newFolder("home"); cwd = tmp.newFolder("cwd")
        repo = File(tmp.newFolder("r"), "my repo \$(touch PWNED_ROOT); 'x'").also { it.mkdirs() }
        git("init", "-q", "-b", "main"); git("config", "user.name", "T"); git("config", "user.email", "t@example.org"); git("config", "commit.gpgsign", "false")
        File(repo, "tracked.txt").writeText("one\n"); File(repo, "sub dir").mkdirs(); File(repo, "sub dir/in.txt").writeText("in\n")
        git("add", "-A"); git("commit", "-q", "-m", "first")
    }

    private fun env(pb: ProcessBuilder): ProcessBuilder { pb.environment().apply { put("HOME", home.absolutePath); put("GIT_CONFIG_GLOBAL", "/dev/null"); put("GIT_CONFIG_NOSYSTEM", "1"); put("GIT_AUTHOR_NAME", "T"); put("GIT_AUTHOR_EMAIL", "t@example.org"); put("GIT_COMMITTER_NAME", "T"); put("GIT_COMMITTER_EMAIL", "t@example.org") }; return pb }
    private fun git(vararg a: String): String = env(ProcessBuilder(listOf("git") + a).directory(repo).redirectErrorStream(true)).start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun sh(cmd: String): String = env(ProcessBuilder("sh", "-c", cmd).directory(cwd).redirectErrorStream(true)).start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun create(folder: File, name: String) = parseWorktree(sh(worktreeAddCommand(folder.canonicalPath, name)))
    private fun nothingElsewhere() { for (n in listOf("PWNED_ROOT", "PWNED_NAME")) assertFalse(n, File(cwd, n).exists() || File(repo, n).exists() || File(tmp.root, n).exists() || File(home, n).exists()) }

    @Test fun aWorktreeIsMadeNextToTheRepositoryOnItsOwnBranchAndTheOriginalStaysAsItWas() {
        File(repo, "dirty.txt").writeText("not committed\n")
        val r = create(repo, "claude-demo")
        assertTrue(r.toString(), r is WorktreeResult.Created)
        val dir = File((r as WorktreeResult.Created).folder)
        assertEquals(File(repo.canonicalPath + ".worktrees/claude-demo").canonicalPath, dir.canonicalPath)
        assertTrue(File(dir, "tracked.txt").exists()); assertFalse("uncommitted files are not carried over", File(dir, "dirty.txt").exists())
        assertEquals("hc/claude-demo", sh("git -C ${io.harnesscontrol.app.sessions.shq(dir.path)} symbolic-ref --short HEAD").trim())
        assertEquals("main", git("symbolic-ref", "--short", "HEAD").trim())
        assertTrue(git("worktree", "list", "--porcelain").contains("branch refs/heads/hc/claude-demo"))
        nothingElsewhere()
    }

    @Test fun startedInASubfolderTheSessionOpensInTheSameSubfolderOfTheWorktree() {
        val r = create(File(repo, "sub dir"), "claude-sub") as WorktreeResult.Created
        assertEquals("sub dir", File(r.folder).name); assertTrue(File(r.folder, "in.txt").exists()); assertFalse(r.folder.endsWith("/"))
    }

    @Test fun theRepositorysOwnHooksDoNotRunWhenTheWorkingCopyIsMade() {
        File(repo, ".git/hooks/post-checkout").apply { writeText("#!/bin/sh\ntouch \"$home/HOOK_RAN\"\n"); setExecutable(true) }
        assertTrue(create(repo, "hooked") is WorktreeResult.Created); assertFalse("a hook of the repository ran", File(home, "HOOK_RAN").exists())
    }

    @Test fun failuresAreToldApart() {
        assertEquals(WorktreeFailure.NO_REPO, (create(tmp.newFolder("plain"), "x1") as WorktreeResult.Failed).why)
        assertEquals(WorktreeFailure.NO_FOLDER, (create(File(tmp.root, "missing"), "x2") as WorktreeResult.Failed).why)
        assertTrue(create(repo, "twice") is WorktreeResult.Created)
        assertEquals(WorktreeFailure.EXISTS, (create(repo, "twice") as WorktreeResult.Failed).why)
        git("branch", "hc/taken")
        assertEquals(WorktreeFailure.BRANCH_TAKEN, (create(repo, "taken") as WorktreeResult.Failed).why)
        assertFalse("nothing was made for a taken branch", File(repo.canonicalPath + ".worktrees/taken").exists())
    }

    @Test fun aNameThatIsNotASessionNameNeverReachesTheShell() {
        try { worktreeAddCommand(repo.path, "a;touch PWNED_NAME"); org.junit.Assert.fail("accepted") } catch (e: IllegalArgumentException) { }
        nothingElsewhere()
    }

    @Test fun noAnswerFromTheServerIsAFailureNotACrash() = runBlocking {
        assertEquals(WorktreeFailure.FAILED, (createWorktree({ null }, repo.path, "n1") as WorktreeResult.Failed).why)
        val r = createWorktree({ cmd -> sh(cmd) }, repo.canonicalPath, "n2")
        assertTrue(r is WorktreeResult.Created)
    }

    @Test fun theSwitchNeverBecomesAParameterOfTheAgent() {
        val claude = HARNESSES.first { it.id == "claude" }
        assertEquals(agentWords(claude, "/u/claude", StartOptions())!!.words, agentWords(claude, "/u/claude", StartOptions().toggled(WORKTREE_OPT, true))!!.words)
    }
}
