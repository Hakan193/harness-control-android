package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectErrorsTest {
    @Test fun refusedAndTimeoutAreToldApart() {
        assertEquals("refused", classifyConnectError("TransportException: Failed to connect to 10.0.0.1:22. Tried 1 addresses. Errors: Connection refused"))
        assertEquals("timeout", classifyConnectError("TimeoutException: connect timed out"))
        assertEquals("timeout", classifyConnectError("SocketTimeoutException: Connect timeout"))
    }

    @Test fun otherErrorsStayUnclassified() {
        assertNull(classifyConnectError("TransportException: Network is unreachable"))
        assertNull(classifyConnectError(""))
    }
}
