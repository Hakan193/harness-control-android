package io.harnesscontrol.app.voice.auto

import org.json.JSONObject

/** The small grammar handed to the offline recognizer (Vosk): only the wanted words, and "[unk]" for everything else, so that talk is never taken for a word. */
fun wakeGrammar(words: List<String>): String =
    (words.map { w -> w.lowercase().replace("\"", "").trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() } + "[unk]").joinToString(", ", "[", "]") { "\"$it\"" }

/** The text of a result or partial result of Vosk (`{"text": ...}` or `{"partial": ...}`); empty for anything else. */
fun voskText(json: String): String = try { JSONObject(json).let { it.optString("text", it.optString("partial", "")) } } catch (_: Exception) { "" }

/** [text] if it is exactly one of the [words] (not "[unk]", not two words, not part of a word); else null. */
fun spotted(text: String, words: List<String>): String? = text.trim().takeIf { it.isNotEmpty() && it in words }
