package io.harnesscontrol.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.5 Teilen und Weiterleiten, watcher: no way sends a picture past the preview. It reads the source of the app (no Android classes needed) and fails when a new way to send
 * a file appears that is not in the list below, or when one of the known ways loses its route to the preview. Every way in: the paperclip (photo, camera, clipboard, file), the keyboard and
 * the paste of the input field, a share from another app, forwarding inside the app (messages, selection, picture viewer).
 * The folder can be given as -Dhc.src=<.../src>, to run this against another state of the source.
 */
class Teilen095WaechterTest {
    private val root: File = System.getProperty("hc.src")?.let { File(it) }
        ?: generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/java").exists() }.resolve("src")
    private val main = File(root, "main/java")
    private val sources: Map<String, List<String>> = main.walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readLines() }

    private fun code(file: String) = sources.getValue(file).filter { l -> l.trimStart().let { !it.startsWith("//") && !it.startsWith("*") && !it.startsWith("/*") } }
    private fun linesWith(file: String, needle: String) = code(file).filter { needle in it }

    @Test fun everyCallOfUploadFileIsKnownAndOnlyTheSendingOfThePreviewSaysPreviewed() {
        val calls = sources.mapValues { (name, _) -> code(name).filter { "uploadFile(" in it && "fun uploadFile(" !in it } }.filterValues { it.isNotEmpty() }
        assertEquals("a new way to upload a file: it must be a file that is not a picture, or go through the preview", setOf("PictureDrafts.kt", "ShareTarget.kt", "ChatScreens.kt"), calls.keys)
        assertTrue(calls.getValue("PictureDrafts.kt").all { "previewed = true" in it })
        assertTrue(calls.getValue("ShareTarget.kt").all { "previewed" in it })
        assertTrue("the chat itself sends no picture as a file: only the video and the not-picture documents", calls.getValue("ChatScreens.kt").all { "previewed" !in it })
    }

    @Test fun onlyTheViewModelAndTheChannelSendFilesAndTheViewModelRefusesAPictureWithoutThePreview() {
        val senders = sources.keys.filter { n -> code(n).any { "sendFile(" in it } }.toSet()
        assertEquals(setOf("AppViewModel.kt", "ServerChat.kt"), senders)
        assertTrue(linesWith("AppViewModel.kt", "if (!previewed && PictureGate.isPicture(").isNotEmpty())
    }

    @Test fun everyWayOfThePaperclipAndTheInputFieldEndsInThePreview() {
        for (marker in listOf("PickMultipleVisualMedia(MAX_PICTURES)", "ActivityResultContracts.TakePicture()", "cachePasted(ctx, u)", "ActivityResultContracts.OpenDocument()")) {
            val hits = linesWith("ChatScreens.kt", marker)
            assertTrue("$marker is gone or not found", hits.isNotEmpty())
            assertTrue("$marker does not lead to addPictures: $hits", hits.all { "addPictures" in it })
        }
        assertTrue(linesWith("ChatScreens.kt", "ActivityResultContracts.OpenDocument()").all { "PictureGate.isPicture" in it && "vm.uploadFile(ref, uri)" in it }) // "attach file": a picture to the preview, the rest as a file
        assertTrue(linesWith("ChatScreens.kt", "onImage = if").all { "addPictures" in it }) // the keyboard and the paste of the field
    }

    @Test fun theShareFromAnotherAppAndTheForwardingInsideTheAppOpenTheSameChoiceOfChats() {
        assertTrue(linesWith("ShareTarget.kt", "ShareInbox.offer(Shared(text, files)").isNotEmpty())
        assertTrue(sources.keys.none { n -> n != "ShareTarget.kt" && code(n).any { "ShareInbox.pending =" in it } })
        assertTrue(linesWith("ChatScreens.kt", "private suspend fun shareOut").all { "forwardInApp(" in it })
        assertTrue(linesWith("ChatScreens.kt", "ACTION_SEND").isEmpty()) // no more straight way to the share menu of the system ("open with" is another thing): it is the choice of chats first
        assertTrue(linesWith("ImageViewer.kt", "ACTION_SEND").isEmpty()); assertTrue(linesWith("ImageViewer.kt", "ShareInbox.offer(").isNotEmpty())
    }

    @Test fun theOldDialogWithOneRadioButtonAndTheDirectUploadAreGone() {
        assertTrue(linesWith("ShareTarget.kt", "RadioButton").isEmpty()); assertTrue(linesWith("ShareTarget.kt", "AlertDialog(").isEmpty())
        assertTrue(sources.keys.none { n -> code(n).any { "uploadAll(" in it } })
    }

    @Test fun everyTextOfTheFlowExistsInBothLanguagesAndIsUsed() {
        fun names(dir: String) = Regex("""(?:string|plurals) name="([^"]+)"""").findAll(File(root, "main/res/$dir/strings_095t.xml").readText()).map { it.groupValues[1] }.toSet()
        val en = names("values"); val de = names("values-de")
        assertTrue(en.isNotEmpty()); assertEquals(en, de)
        val used = Regex("""R\.(?:string|plurals)\.(sf_[a-z_]+)""").findAll(sources.values.flatten().joinToString("\n")).map { it.groupValues[1] }.toSet()
        assertTrue("used but not defined: ${used - en}", en.containsAll(used))
        assertTrue("defined but not used: ${en - used}", used.containsAll(en))
    }

    @Test fun aPreviewEmptiedByTakingPicturesOutDropsThemForGoodInsteadOfStepBack() {
        val ui = code("ShareFlowUi.kt")
        assertTrue("the way out of the preview must drop the pictures when none is left", ui.any { "val leavePreview" in it && "dropPictures()" in it && "drafts.items.isEmpty()" in it })
        assertTrue(ui.any { "onCancel = leavePreview" in it })
        assertTrue("the originals are not prepared again once dropped", ui.any { "pictures.isEmpty()) return" in it })
        assertTrue("the files the preview made are tracked and deleted, also the ones taken out one by one", ui.any { "snapshotFlow { ss.drafts.items" in it && "notePrepared()" in it } && ui.any { "discardFiles(appCtx, prepared.toList())" in it })
    }

    @Test fun nothingThatMayHaveArrivedIsSentAgainByItself() {
        val ui = code("ShareFlowUi.kt"); val st = code("ShareTarget.kt")
        assertTrue("a file goes out only through the look into the chat", ui.any { "withLook(ref," in it && "uploadOne(" in it })
        assertTrue(ui.any { "withLook(ref," in it && "sendText(vm, ref, text, cid)" in it })
        assertTrue("a lost answer is a maybe, not a plain failure", st.any { "null, \"network\" -> Step.Maybe" in it } && ui.any { "Step.Maybe(failTextOf" in it })
        assertTrue("the user's word is asked on the result screen", ui.any { "onResolve(key, true)" in it } && ui.any { "onResolve(key, false)" in it })
        assertTrue("no loop around the upload that repeats it", sources.getValue("ShareTarget.kt").none { "repeat(" in it && "uploadFile" in it })
    }
}
