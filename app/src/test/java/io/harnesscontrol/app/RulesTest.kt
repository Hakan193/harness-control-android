package io.harnesscontrol.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Project rules that are checked by looking at the sources. */
class RulesTest {
    private val main = File("src/main")

    @Test fun noLoggingAnywhere() {
        val bad = Regex("""android\.util\.Log|\bLog\.[dviwe]\(|println\(|printStackTrace|Timber|System\.(out|err)""")
        val hits = main.walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().withIndex().filter { bad.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }.toList()
        assertTrue("log/print calls found: $hits", hits.isEmpty())
    }

    @Test fun onlyTheNeededPermissions() {
        val m = File(main, "AndroidManifest.xml").readText()
        // every entry needs a reason; "no analytics, no cloud" stays true: nothing here reads personal data
        val allowed = setOf(
            "android.permission.INTERNET", // the connections the user starts
            "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_SPECIAL_USE", // keep the open session alive
            "android.permission.FOREGROUND_SERVICE_MICROPHONE", // the automatic mode may keep the microphone open with the screen off (service type microphone, Android 14)
            "android.permission.POST_NOTIFICATIONS", // the "connection stays open" notice
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", // battery assistant: the system dialog, nothing else
            "android.permission.CAMERA", // scanning an invitation QR code, only while the scan screen is open
            "android.permission.REQUEST_INSTALL_PACKAGES", // the "Install" button of an .apk the assistant sent (a card with Save, Open and Install): only after a tap, the system installer does the rest
            "android.permission.ACCESS_NETWORK_STATE", // only reads whether the phone is online: network voices of the speech engine are used when it is (no prompt, nothing leaves the phone)
            "android.permission.POST_PROMOTED_NOTIFICATIONS", // 0.9.2 C: the live display of a working chat may be a "live update" in the status bar (Android 16); without it the same notification is an ordinary ongoing one
            "android.permission.RECORD_AUDIO", // dictation into the chat field: the phone's own recognizer listens; asked only when the microphone button is first tapped
        )
        val found = Regex("""uses-permission android:name="([^"]+)"""").findAll(m).map { it.groupValues[1] }.toSet()
        assertTrue("unexpected permissions: ${found - allowed}", found == allowed)
        assertTrue(m.contains("""android:allowBackup="false""""))
    }

    @Test fun theMicrophoneIsOnlyAskedForOnATapAndNeverAtStart() {
        // RECORD_AUDIO is requested from the chat screen's microphone button only: not in the activity, the view model or the voice package
        val users = main.walkTopDown().filter { it.extension == "kt" && it.readText().contains("RECORD_AUDIO") }.map { it.name }.toSet()
        assertTrue("RECORD_AUDIO named in: $users", users == setOf("ChatScreens.kt"))
        val chat = File(main, "java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
        assertTrue("asked inside the tap handler", Regex("""val tapMic = \{.*?askMic\.launch\(android\.Manifest\.permission\.RECORD_AUDIO\)""", RegexOption.DOT_MATCHES_ALL).containsMatchIn(chat))
        assertTrue("the permission is declared with its reason", File(main, "AndroidManifest.xml").readText().contains("asked when the microphone button is tapped for the first time"))
    }

    @Test fun theMarkdownViewFetchesNothingAndRunsNoHtml() {
        // messages are drawn by our own parser into plain Compose text: no pictures from the net, no HTML, no web view, no automatic opening of links
        for (name in listOf("MarkdownView.kt", "Markdown.kt")) {
            val f = main.walkTopDown().first { it.name == name }.readText()
            assertTrue(name, !Regex("""WebView|AsyncImage|coil|Html\.fromHtml|HtmlCompat|URL\(|openConnection|LinkAnnotation\.Url|UriHandler|startActivity""").containsMatchIn(f))
        }
        val chat = File(main, "java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
        assertTrue("a link is only opened from the confirm dialog", chat.indexOf("startActivity") > chat.indexOf("pendingLink?.let"))
    }

    @Test fun everyTimeAndDateGoesThroughTimeFormat() {
        // 24 hours and German dates everywhere (no AM/PM, whatever the phone's language): no other code may format a time or a date
        val bad = Regex("""DateFormat\.get|ofLocalized(Time|Date|DateTime)|SimpleDateFormat|DateUtils\.formatDateTime|"h+:mm|"hh|:mm a"|text\.format\.""")
        val hits = main.walkTopDown().filter { it.extension == "kt" && it.name != "TimeFormat.kt" }
            .flatMap { f -> f.readLines().withIndex().filter { bad.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }.toList()
        assertTrue("times or dates formatted outside TimeFormat: $hits", hits.isEmpty())
    }

    @Test fun noEmojiOrSymbolCharactersAreUsedAsIcons() {
        // icons are vectors of one family (Material Symbols Rounded); no arrows, ticks, squares, emoji or the like in the code of the screens
        val symbols = Regex("[\\u2190-\\u21FF\\u2300-\\u23FF\\u25A0-\\u27BF\\u2900-\\u297F\\u29D7\\u2B00-\\u2BFF\\x{1F000}-\\x{1FAFF}]")
        val hits = File(main, "java/io/harnesscontrol/app/ui").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().withIndex().filter { !it.value.trimStart().startsWith("*") && !it.value.trimStart().startsWith("//") && symbols.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }.toList()
        assertTrue("symbol characters in screens: $hits", hits.isEmpty())
    }

    @Test fun theIconFamilyAndItsLicenceAreListed() {
        assertTrue(File("../NOTICE").readText().contains("Material Symbols"))
        val about = File(main, "res/values/strings.xml").readText() + File(main, "res/values-de/strings.xml").readText()
        assertTrue(Regex("Material Symbols.{0,40}Apache").containsMatchIn(about))
    }

    @Test fun theChatNeverSendsKeysOnlyTheTerminalViewMay() {
        // PROTOKOLL.md 4: `key` is for the terminal view (it types itself, over SSH); no code of the chat calls it, and "terminal_view" is written in one place only
        val uses = File(main, "java").walkTopDown().filter { it.extension == "kt" }.filter { Regex("""(client|ch|proto|KanalV1)\??\.key\(""").containsMatchIn(it.readText()) }.map { it.name }.toSet()
        assertEquals("only the client hands keys to the protocol: $uses", setOf("Channel.kt"), uses)
        val where = File(main, "java").walkTopDown().filter { it.extension == "kt" && it.readText().contains("terminal_view") }.map { it.name }.toSet()
        assertEquals(setOf("Events.kt"), where)
    }

    @Test fun noNameOfAnotherProductIsInTheRepository() {
        // the app is for everybody: no mention of the products it was made next to (the pattern is built in pieces so that this file does not match itself)
        val bad = Regex(listOf("AID" + "INOS", "KIllu" + "minati", "HA" + "BS").joinToString("|"), RegexOption.IGNORE_CASE)
        val roots = listOf(File("src"), File("../NOTICE"), File("../README.md"), File("build.gradle.kts"))
        val hits = roots.filter { it.exists() }.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "xml", "txt", "md", "kts", "json", "") }.toList() }
            .flatMap { f -> f.readLines().withIndex().filter { bad.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }
        assertTrue("names in the repository: $hits", hits.isEmpty())
    }

    @Test fun openWithOffersTheOtherAppsAndNotThisOne() {
        val chat = File(main, "java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
        assertTrue(chat.contains("EXTRA_EXCLUDE_COMPONENTS") && chat.contains("MainActivity::class.java"))
        assertTrue("no plain VIEW intent for the files of the chat", !chat.contains("ACTION_VIEW).setDataAndType(uriOf"))
    }

    @Test fun nothingRecordsOrSavesAudio() {
        // dictation hands the sound to the phone's own recognizer. Two files open the microphone themselves and keep the sound in memory only (never a file):
        // the dictation through a provider the user set up (CloudRecognizer.kt) and the offline wake word (voice/auto/VoskWake.kt). No other file may open an audio recorder.
        val bad = Regex("""AudioRecord|MediaRecorder|synthesizeToFile""")
        val allowed = setOf("CloudRecognizer.kt", "VoskWake.kt")
        val hits = main.walkTopDown().filter { it.extension == "kt" && it.name !in allowed }.filter { bad.containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertTrue("audio recorders found in: $hits", hits.isEmpty())
        val cloud = main.walkTopDown().first { it.name == "CloudRecognizer.kt" }.readText()
        assertTrue("the recording never goes to disk", !Regex("""File|FileOutputStream|writeBytes|MediaRecorder\.|openFileOutput""").containsMatchIn(cloud.replace("MediaRecorder.AudioSource", "")))
        val wake = main.walkTopDown().first { it.name == "VoskWake.kt" }.readText()
        assertTrue("the wake word recognizer writes sound somewhere", !Regex("""MediaRecorder|FileOutputStream|FileWriter|outputStream|writeBytes|RandomAccessFile|Files\.write|synthesizeToFile|openFileOutput""").containsMatchIn(wake))
    }

    @Test fun mainScreensUseNoJargon() {
        // Guideline: no technical words in normal texts; only strings named details_* may use them.
        val jargon = Regex("""\b(ssh|pty|pane|send-keys|host.?key)\b""", RegexOption.IGNORE_CASE)
        for (dir in listOf("values", "values-de")) {
            val xml = File(main, "res/$dir/strings.xml").readText()
            for (m in Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
                val (name, text) = m.destructured
                if (name.startsWith("details_")) continue
                assertTrue("$dir/$name uses jargon: $text", !jargon.containsMatchIn(text))
            }
        }
    }

    @Test fun everyStringExistsInBothLanguages() {
        fun names(dir: String) = Regex("""<string name="([^"]+)"""").findAll(File(main, "res/$dir/strings.xml").readText()).map { it.groupValues[1] }.toSet()
        assertTrue("missing in de: ${names("values") - names("values-de")}", (names("values") - names("values-de")).isEmpty())
        assertTrue("missing in en: ${names("values-de") - names("values")}", (names("values-de") - names("values")).isEmpty())
    }

    @Test fun everyScreenHasAHelpText() {
        val strings = File(main, "res/values/strings.xml").readText()
        for (n in listOf("help_list", "help_edit", "help_keys", "help_terminal", "help_backup", "help_chats", "help_chat", "help_preview", "help_share", "help_sessions", "help_newsession", "help_changes", "help_voice", "auto_tut_1_text", "auto_tut_2_text", "auto_tut_3_text", "auto_tut_4_text")) assertTrue("no $n", strings.contains("""name="$n""""))
    }

    @Test fun unencryptedTrafficOnlyToThePhoneItself() {
        val m = File(main, "AndroidManifest.xml").readText()
        assertTrue(m.contains("""android:networkSecurityConfig="@xml/network_security_config""""))
        val c = File(main, "res/xml/network_security_config.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        assertTrue(c.contains("""<base-config cleartextTrafficPermitted="false""""))
        assertTrue("only this phone itself (localhost, 127.0.0.1) may be cleartext: $c", Regex("""<domain[^>]*>([^<]*)</domain>""").findAll(c).map { it.groupValues[1] }.toList() == listOf("localhost", "127.0.0.1"))
    }

    @Test fun theBuiltInBrowserIsLockedDown() {
        val w = File(main, "java/io/harnesscontrol/app/ui/PreviewScreen.kt").readText()
        for (must in listOf("settings.allowFileAccess = false", "settings.allowContentAccess = false", "MIXED_CONTENT_NEVER_ALLOW", "setGeolocationEnabled(false)", "shouldOverrideUrlLoading", "request.url.host != \"\${proxy.token}.localhost\"")) assertTrue("missing: $must", w.contains(must))
        for (never in listOf("AllowUniversalAccess", "addJavascriptInterface", "onShowFileChooser", "setDownloadListener", "onGeolocationPermissionsShowPrompt")) assertTrue("must not use: $never", !w.contains(never))
    }
}
