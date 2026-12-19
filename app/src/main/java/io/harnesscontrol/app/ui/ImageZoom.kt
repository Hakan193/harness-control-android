package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.TextItem

/** The pictures of the chat that can be shown (fetched through the channel), in the order of the chat: the pages of the viewer. */
fun imagesOf(items: List<Item>): List<Attachment> = items.filterIsInstance<TextItem>().mapNotNull { it.attachment }.filter { it.isImage && it.fileId != null }
