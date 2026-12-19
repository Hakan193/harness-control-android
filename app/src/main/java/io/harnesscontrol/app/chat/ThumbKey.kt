package io.harnesscontrol.app.chat

/** 0.9.5: the key of a chat picture in the shared picture memory (ui/MediaThumbs.kt, bound by thumbBudget): file, its last change and the size it was read at, so that a changed file or another size never gets a wrong picture. */
fun chatThumbKey(path: String, lastModified: Long, maxPx: Int): String = "chat$maxPx:$lastModified:$path"
