package io.harnesscontrol.app.changes

import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceFilesTest {
    private fun untracked(p: String) = FileChange(p, '?', '?')

    @Test fun theTwoFilesOfTheServiceStayHiddenWhileNewAndUntracked() {
        val mine = untracked("app.py"); val sub = untracked("sub/.claude/settings.json"); val other = untracked(".claude/other.json")
        val all = listOf(untracked(".claude/settings.json"), mine, untracked(".mcp.json"), sub, other)
        assertEquals(listOf(mine, sub, other), withoutServiceFiles(all))
    }

    @Test fun aFileTheRepositoryAlreadyTracksStaysVisible() {
        val tracked = listOf(FileChange(".mcp.json", ' ', 'M'), FileChange(".claude/settings.json", 'M', ' '), FileChange(".mcp.json", 'A', ' '))
        assertEquals(tracked, withoutServiceFiles(tracked))
    }
}
