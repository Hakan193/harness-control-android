package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartPasteTest {
    private fun p(s: String) = SmartPaste.parse(s)

    @Test fun fullSshLineWithPortAfterDestination() =
        assertEquals(PastedServer("benutzer", "host", 2222), p("ssh benutzer@host -p 2222"))

    @Test fun portOptionBeforeDestination() =
        assertEquals(PastedServer("benutzer", "server.example.org", 2222), p("ssh -p 2222 benutzer@server.example.org"))

    @Test fun attachedPortOption() = assertEquals(PastedServer("u", "h", 2200), p("ssh -p2200 u@h"))

    @Test fun userAtHostColonPort() = assertEquals(PastedServer("benutzer", "host", 2222), p("benutzer@host:2222"))

    @Test fun userAtHostOnly() = assertEquals(PastedServer("benutzer", "192.0.2.5", null), p("  benutzer@192.0.2.5\n"))

    @Test fun bareHost() = assertEquals(PastedServer(null, "myserver", null), p("myserver"))

    @Test fun sshUrl() = assertEquals(PastedServer("benutzer", "host", 2222), p("ssh://benutzer@host:2222/"))

    @Test fun loginOptionAndIgnoredOptions() =
        assertEquals(PastedServer("benutzer", "host", 22), p("ssh -o StrictHostKeyChecking=no -i ~/.ssh/key -l benutzer host -p 22"))

    @Test fun ipv6InBrackets() = assertEquals(PastedServer("u", "::1", 2222), p("ssh u@[::1] -p 2222"))

    @Test fun remoteCommandAfterDestinationIsIgnored() = assertEquals(PastedServer("u", "h", null), p("ssh u@h ls -la"))

    @Test fun uppercaseSsh() = assertEquals(PastedServer("u", "h", 2222), p("SSH u@h -p 2222"))

    @Test fun rejectsNonsense() {
        assertNull(p(""))
        assertNull(p("   "))
        assertNull(p("hello world"))
        assertNull(p("u@h:99999"))
        assertNull(p("u@h:abc"))
        assertNull(p("ssh -p"))
        assertNull(p("@host"))
        assertNull(p("ssh"))
        assertNull(p("ho st"))
    }
}
