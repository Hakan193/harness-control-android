package io.harnesscontrol.app.quick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SlashTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun names(l: List<SlashCommand>) = l.map { it.name }

    @Test fun claudeHasItsCommandsAndModelAndCompactTakeOrNeedNoArgument() {
        val l = Slash.builtIn("claude")
        for (n in listOf("model", "compact", "clear", "cost", "usage", "status", "login", "help", "resume", "permissions")) assertTrue(n, n in names(l))
        assertTrue(l.first { it.name == "model" }.takesArg)
        assertFalse(l.first { it.name == "clear" }.takesArg)
        assertEquals(names(l).distinct(), names(l)) // no command twice
    }

    @Test fun anUnknownToolGetsTheShortCommonList() {
        val l = Slash.builtIn("some-new-tool")
        assertTrue(l.isEmpty() || names(l).all { it in setOf("help", "clear", "model", "compact", "status", "exit") })
        assertTrue(Slash.builtIn("codex").isNotEmpty())
    }

    @Test fun commandsReadFromTheSessionAreParsedAndFilesOfOtherKindsIgnored() {
        val out = "C:review-pr.md\nC:notes.txt\nC:deploy.md\nS:pdf\nS:  \nC:.hidden.md\nC:a b.md\nrandom line\nC:../evil.md\nC:sub\n"
        val l = Slash.parseCustom(out)
        assertEquals(listOf("deploy", "pdf", "review-pr"), names(l)) // sorted; only .md files of commands, skill folders; no hidden, no spaces, no path tricks
        assertTrue(l.all { it.custom })
    }

    @Test fun builtInComesFirstAndACustomCommandOfTheSameNameDoesNotReplaceIt() {
        val m = Slash.merge(listOf(SlashCommand("clear"), SlashCommand("model", true)), listOf(SlashCommand("deploy", custom = true), SlashCommand("clear", custom = true)))
        assertEquals(listOf("clear", "model", "deploy"), names(m))
        assertFalse(m.first { it.name == "clear" }.custom)
    }

    @Test fun typingASlashSuggestsByPrefixThenByContainsAndStopsAtAnArgument() {
        val l = listOf("compact", "context", "cost", "clear", "recompose", "model").map { SlashCommand(it) }
        assertEquals(listOf("compact", "context", "cost", "clear", "recompose", "model"), names(Slash.suggest(l, "/")).take(6))
        assertEquals(listOf("compact", "context", "cost", "recompose"), names(Slash.suggest(l, "/co")))
        assertEquals(listOf("compact", "recompose"), names(Slash.suggest(l, "/comp")))
        assertTrue(Slash.suggest(l, "/model opus").isEmpty()) // an argument is being typed
        assertTrue(Slash.suggest(l, "hello").isEmpty()) // not a command
        assertTrue(Slash.suggest(l, " /co").isEmpty())
        assertEquals(8, Slash.suggest((1..30).map { SlashCommand("c$it") }, "/c").size)
    }

    @Test fun onlyASingleLineThatStartsWithAKnownCommandIsACommand() {
        val l = listOf(SlashCommand("model", true), SlashCommand("clear"))
        assertTrue(Slash.isCommand("/clear", l)); assertTrue(Slash.isCommand("/model opus", l))
        assertFalse(Slash.isCommand("/clearx", l)); assertFalse(Slash.isCommand("/unknown", l))
        assertFalse(Slash.isCommand("/model opus\nsecond line", l)) // a paragraph that starts with a path is a message, not a command
        assertFalse(Slash.isCommand("see /clear", l)); assertFalse(Slash.isCommand("", l))
        assertFalse(Slash.isCommand("/home/user/file.txt", l))
        assertFalse(Slash.isCommand("/clear now", l)) // a command that takes no argument is not one with an argument
    }

    @Test fun modelAliasesAreOffered() {
        assertTrue(Slash.models("claude").containsAll(listOf("opus", "sonnet", "haiku")))
        assertTrue(Slash.models("aider").isEmpty())
    }

    @Test fun theTailOfAScreenDropsBlankEdgesTheMarkerAndKeepsTheLastLines() {
        val raw = "\n\nline1\nline2   \n\nline3\nline4\nHC_SENT\n\n\n"
        assertEquals("line3\nline4", Slash.screenTail(raw, 2))
        assertEquals("line1\nline2\n\nline3\nline4", Slash.screenTail(raw, 10))
        assertEquals("", Slash.screenTail("HC_SENT\n", 5))
    }

    private fun fakeTmux(): File {
        val b = tmp.newFolder("bin")
        File(b, "tmux").apply { writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" >> \"\$d/calls\"; printf '\\n' >> \"\$d/calls\"\ncase \"\$*\" in *display-message*) echo /srv/proj;; *capture-pane*) echo 'Total cost: \$0.42';; esac\n"); setExecutable(true) }
        return b
    }

    private fun run(cmd: String, bin: File): Pair<String, List<List<String>>> {
        val pb = ProcessBuilder("sh", "-c", cmd).directory(tmp.newFolder()).redirectErrorStream(true)
        pb.environment()["PATH"] = bin.absolutePath + ":" + System.getenv("PATH"); pb.environment()["HOME"] = tmp.root.absolutePath
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor()
        val calls = File(bin, "calls").takeIf { it.exists() }?.readText().orEmpty().split("\u0000\n").filter { it.isNotEmpty() }.map { it.split('\u0000') }
        return out to calls
    }

    @Test fun listingCustomCommandsAsksTmuxForTheFolderOfTheSessionAndListsBothPlaces() {
        val bin = fakeTmux()
        File(tmp.root, ".claude/commands").mkdirs(); File(tmp.root, ".claude/commands/mine.md").writeText("x")
        File(tmp.root, ".claude/skills/pdf").mkdirs()
        val (out, calls) = run(Slash.listCustomCommand("hc", "hc-work"), bin)
        assertEquals(listOf("-L", "hc", "display-message", "-p", "-t", "=hc-work:", "#{pane_current_path}"), calls[0])
        assertEquals(listOf("C:mine.md", "S:pdf"), out.lines().filter { it.isNotBlank() })
    }

    @Test fun aCommandIsTypedThenTheScreenIsLookedAt() {
        val (out, calls) = run(Slash.runAndLook("hc", "hc-work", "/cost", "z1", 0), fakeTmux())
        assertEquals(listOf("-L", "hc", "set-buffer", "-b", "hcqz1", "--", "/cost"), calls[0])
        assertTrue(calls.any { it.containsAll(listOf("send-keys", "Enter")) })
        assertEquals(listOf("-L", "hc", "capture-pane", "-p", "-t", "=hc-work:"), calls.last().take(6))
        assertTrue(out, out.contains("Total cost: \$0.42"))
    }
}
