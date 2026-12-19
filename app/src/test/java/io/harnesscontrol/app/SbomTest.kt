package io.harnesscontrol.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The task `sbom` (app/build.gradle.kts) writes a CycloneDX file of what ships in the APK; the unit tests run it first. */
class SbomTest {
    private val bom by lazy { JSONObject(File("build/sbom/harness-control-sbom.cdx.json").readText()) }
    private val components by lazy { bom.getJSONArray("components").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }
    private fun has(group: String, name: String) = components.any { it.optString("group") == group && it.getString("name") == name }

    @Test fun itIsACycloneDxFileOfThisApp() {
        assertEquals("CycloneDX", bom.getString("bomFormat"))
        assertTrue(bom.getString("specVersion").startsWith("1."))
        assertTrue(bom.getString("serialNumber").startsWith("urn:uuid:"))
        val app = bom.getJSONObject("metadata").getJSONObject("component")
        assertEquals("io.harnesscontrol.app", app.getString("name"))
        assertEquals(Regex("""versionName = "([^"]+)"""").find(File("build.gradle.kts").readText())!!.groupValues[1], app.getString("version"))
    }

    @Test fun itNamesVoskAndUnifiedPushAndTheOtherLibrariesWithVersionAndPackageUrl() {
        assertTrue("vosk", has("com.alphacephei", "vosk-android"))
        assertTrue("unifiedpush", has("org.unifiedpush.android", "connector"))
        assertTrue("sshlib", has("org.connectbot.sshlib", "sshlib"))
        assertTrue("bouncy castle", has("org.bouncycastle", "bcprov-jdk18on"))
        for (c in components) {
            assertTrue("no version: ${c.getString("name")}", c.getString("version").isNotBlank())
            assertEquals(c.getString("purl"), "pkg:maven/${c.getString("group")}/${c.getString("name")}@${c.getString("version")}")
        }
    }

    @Test fun everyLibraryDeclaredForTheAppIsInIt_andTestLibrariesAreNot() {
        val gradle = File("build.gradle.kts").readText()
        val declared = Regex("""(?:implementation|runtimeOnly)\("([^":@]+):([^":@]+):([^":@]+)""").findAll(gradle).map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }.toList()
        assertTrue("no declared libraries found", declared.size > 10)
        for ((g, n, v) in declared) assertTrue("missing $g:$n", components.any { it.optString("group") == g && it.getString("name") == n && it.getString("version") == v })
        assertFalse("junit is a test library", has("junit", "junit"))
    }

    @Test fun theDependencyListPointsOnlyAtKnownComponents() {
        val refs = components.map { it.getString("bom-ref") }.toSet()
        val deps = bom.getJSONArray("dependencies")
        assertTrue(deps.length() > 10)
        for (i in 0 until deps.length()) {
            val d = deps.getJSONObject(i)
            assertTrue(d.getString("ref"), d.getString("ref") in refs || d.getString("ref") == "io.harnesscontrol.app")
            val on = d.getJSONArray("dependsOn"); for (j in 0 until on.length()) assertTrue(on.getString(j), on.getString(j) in refs)
        }
    }

    @Test fun theListIsReadFromTheReleaseClasspathAndNotFromAnotherOne() {
        // text pin: debug and release resolve to the same libraries today, so only the source can tell which one the task asks
        val task = File("build.gradle.kts").readText().substringAfter("tasks.register(\"sbom\")")
        assertTrue(task.contains("configurations.getByName(\"releaseRuntimeClasspath\")"))
        assertFalse(task.contains("debugRuntimeClasspath") || task.contains("debugUnitTest"))
    }

    @Test fun theAppDependsOnSomethingAndEveryDependsOnListIsSortedWithoutDuplicates() {
        val deps = bom.getJSONArray("dependencies")
        for (i in 0 until deps.length()) {
            val d = deps.getJSONObject(i); val on = d.getJSONArray("dependsOn").let { a -> (0 until a.length()).map { a.getString(it) } }
            assertEquals(d.getString("ref"), on.distinct().sorted(), on)
            if (d.getString("ref") == "io.harnesscontrol.app") assertTrue(on.isNotEmpty())
        }
    }
}
