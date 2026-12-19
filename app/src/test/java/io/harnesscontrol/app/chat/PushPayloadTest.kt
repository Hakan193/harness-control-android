package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushPayloadTest {
    private fun p(s: String) = parsePush(s.toByteArray(Charsets.UTF_8))

    @Test fun theThreeKindsOfTheServerAreMapped() {
        assertEquals(NoticeKind.REPLY, p("""{"v":1,"kind":"message","session":"work","card":null}""")!!.kind)
        assertEquals(NoticeKind.DONE, p("""{"v":1,"kind":"done","session":"work","card":null}""")!!.kind)
        val c = p("""{"v":1,"kind":"choice","session":"work","card":"c7"}""")!!
        assertEquals(NoticeKind.CHOICE, c.kind); assertEquals("c7", c.card); assertEquals("work", c.session)
    }

    @Test fun anythingUnexpectedIsDroppedNotShown() {
        assertNull(p("not json")); assertNull(p("")); assertNull(p("[]"))
        assertNull(p("""{"v":2,"kind":"message","session":"work"}"""))
        assertNull(p("""{"v":1,"kind":"shell","session":"work"}"""))
        assertNull(p("""{"v":1,"kind":"message"}"""))
        assertNull(p("""{"v":1,"kind":"message","session":""}"""))
        assertNull(p("""{"v":1,"kind":"message","session":"a\nb"}"""))
        assertNull(p("""{"v":1,"kind":"message","session":"${"x".repeat(65)}"}"""))
        assertNull(parsePush(ByteArray(5000) { '{'.code.toByte() }))
    }

    @Test fun aTextFieldOfThePushIsNeverCarriedOver() {
        val n = p("""{"v":1,"kind":"message","session":"work","text":"secret text","body":"x"}""")!!
        assertEquals("work", n.session); assertNull(n.card)
    }

    @Test fun aCardIdThatIsNotPlainIsDropped() {
        assertNull(p("""{"v":1,"kind":"choice","session":"work","card":"c1\u0000x"}""")!!.card)
        assertNull(p("""{"v":1,"kind":"choice","session":"work","card":"${"c".repeat(100)}"}""")!!.card)
    }
}
