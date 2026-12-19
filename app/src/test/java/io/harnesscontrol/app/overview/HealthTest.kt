package io.harnesscontrol.app.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthTest {
    // real output of the test server (service running, docker present, nothing stopped)
    private val real = "SVC\nactive\nDOCKER\nOK\n\n"

    @Test fun realOutputIsAllGreen() {
        val h = parseHealth(real)
        assertEquals("active", h.service); assertEquals(0, h.dockerRestarting); assertEquals(0, h.dockerFailed)
        assertTrue(h.serviceOk); assertTrue(h.dockerOk)
    }

    @Test fun aStoppedServiceIsNotOk() {
        for (s in listOf("inactive", "failed", "activating")) assertFalse(s, parseHealth("SVC\n$s\nDOCKER\nNONE\n").serviceOk)
    }

    @Test fun noUnitAndNoDockerAreNotShownAndNotRed() {
        val h = parseHealth("SVC\nDOCKER\nNONE\n")
        assertNull(h.service); assertNull(h.dockerRestarting); assertNull(h.dockerFailed); assertTrue(h.serviceOk); assertTrue(h.dockerOk)
        assertNull(parseHealth("SVC\nDOCKER\nDENIED\n").dockerFailed) // docker there but not allowed: unknown, not zero
    }

    @Test fun dockerCountsRestartingAndFailedButNotFinishedJobs() {
        val h = parseHealth("SVC\nactive\nDOCKER\nOK\nExited (0) 2 days ago\nExited (137) 3 hours ago\nExited (1) About an hour ago\nRestarting (1) 5 seconds ago\n")
        assertEquals(1, h.dockerRestarting); assertEquals(2, h.dockerFailed); assertFalse(h.dockerOk)
    }

    @Test fun garbageGivesNothing() {
        val h = parseHealth("")
        assertNull(h.service); assertNull(h.dockerRestarting); assertNull(h.dockerFailed)
    }

    @Test fun commandIsReadOnly() {
        for (w in listOf(" rm ", "systemctl --user restart", "systemctl --user stop", "systemctl --user start", "kill", "docker rm", "docker run", "docker restart", "docker stop")) assertFalse(w, HEALTH_COMMAND.contains(w))
    }

    @Test fun dockerIsOnlyOkWhenNothingRestartsAndNothingFailed() {
        assertFalse(parseHealth("SVC\nactive\nDOCKER\nOK\nRestarting (1) 5 seconds ago\n").dockerOk)
        assertFalse(parseHealth("SVC\nactive\nDOCKER\nOK\nExited (1) 5 seconds ago\n").dockerOk)
    }

    @Test fun anExitCodeInTheMiddleOfALineIsNoFailedContainer() {
        assertEquals(0, parseHealth("SVC\nactive\nDOCKER\nOK\nUp 2 days (Exited (1) earlier)\n").dockerFailed)
    }

    @Test fun theCommandAsksForBothExitedAndRestartingContainers() {
        assertTrue(HEALTH_COMMAND.contains("--filter status=restarting")); assertTrue(HEALTH_COMMAND.contains("--filter status=exited"))
    }

    @Test fun theServiceIsTheFirstNonEmptyLineAfterSvc() {
        assertEquals("active", parseHealth("SVC\n\nactive\nDOCKER\nNONE\n").service)
    }
}
