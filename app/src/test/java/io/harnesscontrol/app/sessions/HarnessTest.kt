package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessTest {
    private fun id(args: String) = matchHarness(args)?.id

    @Test fun programsAreRecognisedByTheirName() {
        assertEquals("claude", id("claude")); assertEquals("claude", id("/home/u/.local/bin/claude --resume abc"))
        assertEquals("codex", id("codex --model gpt-5")); assertEquals("gemini", id("gemini")); assertEquals("opencode", id("opencode /home/u/proj"))
        assertEquals("aider", id("aider --model sonnet main.py"))
    }

    @Test fun interpretedProgramsAreRecognisedByTheirScriptOrPackage() {
        assertEquals("claude", id("node /usr/lib/node_modules/@anthropic-ai/claude-code/cli.js --continue"))
        assertEquals("codex", id("node /home/u/.npm-global/lib/node_modules/@openai/codex/bin/codex.js"))
        assertEquals("gemini", id("node /usr/lib/node_modules/@google/gemini-cli/dist/index.js"))
        assertEquals("aider", id("/usr/bin/python3 /home/u/.local/bin/aider --model x"))
        assertEquals("claude", id("/usr/bin/env claude")); assertEquals("claude", id("/bin/sh /home/u/.local/bin/claude"))
        assertEquals("aider", id("python3 -m /x/aider/main.py")) // a package folder named aider
    }

    @Test fun nothingElseIsTakenForAHarness() {
        for (a in listOf("vim claude.txt", "./claude-notes.sh", "bash ./claude-notes.sh", "grep claude /var/log/x", "-bash", "sh -c echo claude", "node server.js", "python3 manage.py runserver", "tmux -L hc new-session -s hc-claude", "ssh claude@host", "cat codex", "")) assertNull(a, id(a))
    }

    @Test fun theListIsDataAndAddsUp() {
        assertTrue(HARNESSES.map { it.id }.containsAll(listOf("claude", "codex", "gemini", "aider", "opencode")))
        assertEquals(HARNESSES.size, HARNESSES.map { it.binary }.toSet().size)
        val extra = HarnessProfile("mine", "Mine", "mytool")
        assertEquals("mine", matchHarness("mytool --x", HARNESSES + extra)?.id)
    }

    @Test fun anEnvPrefixWithVariablesIsSkipped() {
        assertEquals("claude", id("/usr/bin/env FOO=1 claude")); assertNull(id("/usr/bin/env FOO=1"))
    }

    @Test fun theEndingOfAScriptIsNotPartOfItsName() {
        assertEquals("claude", id("node /x/claude.js")); assertEquals("claude", id("node /x/claude.cjs")); assertEquals("aider", id("python3 /x/aider.py"))
    }

    @Test fun claudeCodesHelperProcessesBehindEnvOrNodeAreNoSession() {
        assertNull(id("/usr/bin/env claude daemon run")); assertNull(id("node /x/claude-code/cli.js daemon run"))
        assertEquals("claude", id("/usr/bin/env claude --resume x")) // the subcommand is looked for behind the program, not at the start
    }

    @Test fun aLoginShellIsAnInterpreterToo() {
        assertEquals("claude", id("-bash /home/u/.local/bin/claude"))
    }

    @Test fun aPackageFolderCountsOnlyForAnInterpreter() {
        assertNull(id("/opt/claude-code/bin/tool")); assertEquals("claude", id("node /opt/claude-code/bin/tool"))
    }
}
