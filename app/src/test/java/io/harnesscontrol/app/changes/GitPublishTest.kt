package io.harnesscontrol.app.changes

import io.harnesscontrol.app.sessions.shq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Push and pull request. Real git against a local bare repository (no GitHub); `gh` is a stand-in script in the home folder of the test
 * that writes down what it was called with. Paths, branch name and title are full of shell syntax; nothing may appear outside the temporary folder.
 */
class GitPublishTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var home: File
    private lateinit var cwd: File
    private lateinit var bare: File
    private lateinit var work: File
    private val nastyBranch = "fix/\$(touch\${IFS}PWNED_BRANCH);x'q\"d"

    @Before fun setUp() {
        assumeTrue("git is needed for this test", ProcessBuilder("git", "--version").redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 })
        home = tmp.newFolder("home"); cwd = tmp.newFolder("cwd")
        bare = File(tmp.newFolder("b"), "re mote \$(touch PWNED_REMOTE).git")
        work = File(tmp.newFolder("w"), "my work \$(touch PWNED_WORK); 'x'")
        run(tmp.root, "git", "init", "-q", "--bare", "-b", "main", bare.path)
        run(tmp.root, "git", "clone", "-q", bare.path, work.path)
        git("config", "user.name", "T"); git("config", "user.email", "t@example.org"); git("config", "commit.gpgsign", "false")
        File(work, "a.txt").writeText("one\n"); git("add", "-A"); git("commit", "-q", "-m", "first"); git("push", "-q", "origin", "main"); git("remote", "set-head", "origin", "main")
        File(home, ".local/bin").mkdirs()
        File(home, ".local/bin/gh").apply {
            writeText("#!/bin/sh\nif [ \"\$1\" = auth ]; then [ -e \"\$HOME/gh-nologin\" ] && { echo 'not logged in' >&2; exit 1; }; exit 0; fi\n" +
                "{ for a in \"\$@\"; do printf '[%s]\\n' \"\$a\"; done; pwd; echo ---; } >> \"\$HOME/gh.log\"\n" +
                "[ -e \"\$HOME/gh-fail\" ] && { echo 'a pull request already exists' >&2; exit 1; }\necho 'Creating pull request' >&2; echo https://github.com/x/y/pull/7\n")
            setExecutable(true)
        }
    }

    private fun env(pb: ProcessBuilder): ProcessBuilder { pb.environment().apply { put("HOME", home.absolutePath); put("PATH", "/usr/bin:/bin"); put("GIT_CONFIG_GLOBAL", "/dev/null"); put("GIT_CONFIG_NOSYSTEM", "1"); put("GIT_AUTHOR_NAME", "T"); put("GIT_AUTHOR_EMAIL", "t@example.org"); put("GIT_COMMITTER_NAME", "T"); put("GIT_COMMITTER_EMAIL", "t@example.org") }; return pb }
    private fun run(dir: File, vararg a: String): String = env(ProcessBuilder(a.toList()).directory(dir).redirectErrorStream(true)).start().let { p -> p.inputStream.readBytes().toString(Charsets.UTF_8).also { p.waitFor() } }
    private fun git(vararg a: String) = run(work, "git", *a)
    private fun sh(cmd: String): String = run(cwd, "sh", "-c", cmd)
    private val root get() = work.canonicalPath
    private fun commit(file: String, text: String, msg: String) { File(work, file).writeText(text); git("add", "-A"); git("commit", "-q", "-m", msg) }
    private fun remoteRefs() = run(bare, "git", "for-each-ref", "--format=%(refname) %(objectname)")
    private fun nothingElsewhere() { for (n in listOf("PWNED_BRANCH", "PWNED_REMOTE", "PWNED_WORK", "PWNED_TITLE", "PWNED_BODY", "PWNED_ROOT")) assertFalse(n, listOf(cwd, work, tmp.root, home, File(tmp.root, "w"), File(tmp.root, "b")).any { File(it, n).exists() }) }
    private fun info(gh: Boolean = false) = parsePublishInfo(sh(publishInfoCommand(root, gh)))

    @Test fun theInfoNamesBranchRemoteTargetAndTheCommitsThatAreNotThereYet() {
        git("switch", "-q", "-c", nastyBranch); commit("b.txt", "b\n", "second \$(touch PWNED_TITLE)"); commit("c.txt", "c\n", "third")
        val i = info()!!
        assertEquals(nastyBranch, i.branch); assertEquals("origin", i.remote); assertEquals(bare.path, i.remoteUrl); assertEquals("main", i.base)
        assertEquals(listOf("third", "second \$(touch PWNED_TITLE)"), i.toPush.map { it.subject }); assertEquals(i.toPush, i.forPr)
        assertTrue(i.toPush.all { it.hash.length >= 7 }); assertNull(i.gh); nothingElsewhere()
    }

    @Test fun noRemoteOrADetachedHeadIsNoPublishInfo() {
        git("remote", "remove", "origin"); assertNull(info())
        git("switch", "-q", "--detach"); assertNull(info())
    }

    @Test fun afterThePushOnlyNewCommitsAreToPushButThePullRequestStillHasAll() {
        git("switch", "-q", "-c", "feat"); commit("b.txt", "b\n", "second")
        assertTrue(sh(pushCommand(root, "origin", "feat")).let(::pushed))
        commit("c.txt", "c\n", "third")
        val i = info()!!
        assertEquals(listOf("third"), i.toPush.map { it.subject }); assertEquals(listOf("third", "second"), i.forPr.map { it.subject })
    }

    @Test fun aPushSendsOnlyThatBranchAndSetsTheUpstream() {
        git("switch", "-q", "-c", nastyBranch); commit("b.txt", "b\n", "second")
        git("branch", "other", "HEAD~1"); git("branch", "private-work")
        val out = sh(pushCommand(root, "origin", nastyBranch))
        assertTrue(out, pushed(out))
        val head = git("rev-parse", "HEAD").trim()
        val refs = remoteRefs()
        assertTrue(refs, refs.lines().contains("refs/heads/$nastyBranch $head")); assertFalse(refs, refs.contains("other") || refs.contains("private-work"))
        assertEquals("origin", git("config", "branch.$nastyBranch.remote").trim()); nothingElsewhere()
    }

    @Test fun hooksStayOffUnlessAskedFor() {
        git("switch", "-q", "-c", "feat"); commit("b.txt", "b\n", "second")
        File(work, ".git/hooks/pre-push").apply { writeText("#!/bin/sh\ntouch \"$home/HOOK_RAN\"\n"); setExecutable(true) }
        assertTrue(pushed(sh(pushCommand(root, "origin", "feat")))); assertFalse("the hook ran although it was not asked for", File(home, "HOOK_RAN").exists())
        commit("c.txt", "c\n", "third")
        assertTrue(pushed(sh(pushCommand(root, "origin", "feat", hooks = true)))); assertTrue(File(home, "HOOK_RAN").exists())
    }

    @Test fun aRejectedPushIsNotForcedAndSaysWhy() {
        git("switch", "-q", "-c", "feat"); commit("b.txt", "b\n", "mine"); assertTrue(pushed(sh(pushCommand(root, "origin", "feat"))))
        val other = File(tmp.newFolder("o"), "c"); run(tmp.root, "git", "clone", "-q", bare.path, other.path)
        run(other, "git", "switch", "-q", "feat"); File(other, "x.txt").writeText("x"); run(other, "git", "add", "-A"); run(other, "git", "commit", "-q", "-m", "theirs"); run(other, "git", "push", "-q", "origin", "feat")
        val before = remoteRefs()
        commit("d.txt", "d\n", "diverging")
        val out = sh(pushCommand(root, "origin", "feat"))
        assertFalse(out, pushed(out)); assertEquals(before, remoteRefs()); assertTrue(gitMessage(out).isNotBlank())
    }

    @Test fun nothingInGitKtCanPushAndACommitStaysOnThisMachine() {
        git("switch", "-q", "-c", "feat"); File(work, "n.txt").writeText("n\n")
        val s = parseStatus(sh(statusCommand(root)))!!
        assertTrue(committed(sh(commitCommand(root, s.files, "local only"))))
        assertFalse(remoteRefs().contains("feat"))
        assertFalse(Regex("git[^\\n]* push").containsMatchIn(File("src/main/java/io/harnesscontrol/app/changes/Git.kt").readText().lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/**") }.joinToString("\n")))
    }

    @Test fun refusesWhatCouldBeReadAsAnOption() {
        for ((r, b) in listOf("-oevil" to "feat", "origin" to "-delete", "" to "feat", "origin" to "a b", "origin" to "a\nb")) {
            try { pushCommand(root, r, b); org.junit.Assert.fail("accepted $r $b") } catch (e: IllegalArgumentException) { }
        }
        assertNull(prTitleOk("")); assertNull(prTitleOk("two\nlines")); assertNull(prTitleOk("a\u0000b")); assertEquals("fine", prTitleOk("  fine "))
    }

    @Test fun theGhCheckTellsMissingFromNotLoggedInFromFine() {
        git("switch", "-q", "-c", "feat"); commit("b.txt", "b\n", "second")
        assertEquals(GhState.OK, info(gh = true)!!.gh)
        File(home, "gh-nologin").writeText(""); assertEquals(GhState.NOT_LOGGED_IN, info(gh = true)!!.gh)
        File(home, ".local/bin/gh").delete()
        assumeFalse("a real gh is installed on this machine", listOf("/usr/bin/gh", "/bin/gh", "/usr/local/bin/gh").any { File(it).exists() })
        assertEquals(GhState.MISSING, info(gh = true)!!.gh)
    }

    @Test fun theBodyListsTheCommitsAndTheTitleBodyGoToGhAsPlainArguments() {
        git("switch", "-q", "-c", nastyBranch); commit("b.txt", "b\n", "second")
        val title = "T \$(touch PWNED_TITLE) 'q' \"d\" `touch PWNED_BODY`"
        val body = prBody(info()!!.forPr) + "\n\$(touch PWNED_BODY)"
        val out = sh(prCommand(root, "main", nastyBranch, title, body))
        assertEquals("https://github.com/x/y/pull/7", prUrl(out)); assertTrue(out, out.contains("HC_PR_DONE"))
        val log = File(home, "gh.log").readText().lines()
        assertEquals(listOf("[pr]", "[create]", "[--base]", "[main]", "[--head]", "[$nastyBranch]", "[--title]", "[$title]", "[--body]"), log.take(9))
        assertTrue(log.drop(9).first().startsWith("[- second")); assertEquals(work.canonicalPath, log.last { it.startsWith("/") }); nothingElsewhere()
    }

    @Test fun withoutATargetNoBaseIsGivenAndAFailureKeepsGhsOwnWords() {
        val out = sh(prCommand(root, null, "feat", "t", "b")); assertEquals("https://github.com/x/y/pull/7", prUrl(out))
        assertFalse(File(home, "gh.log").readText().contains("--base"))
        File(home, "gh-fail").writeText("")
        val bad = sh(prCommand(root, "main", "feat", "t", "b"))
        assertNull(prUrl(bad)); assertFalse(bad.contains("HC_PR_DONE")); assertTrue(gitMessage(bad), gitMessage(bad).contains("already exists"))
    }
}
