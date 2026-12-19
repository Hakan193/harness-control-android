package io.harnesscontrol.app.chat

import org.connectbot.sshlib.SftpClient

sealed interface SendOutcome {
    /** [item] is what the conversation shows for it. */
    class Sent(val item: TextItem) : SendOutcome

    /**
     * Not sent; [reason] is a short code for the screen to turn into words: network, refused:<code>, nofiles, file:<detail>.
     * [safeToRepeat] (0.9.5): the service tells a repeat by the id of the send, so sending it again with the same id cannot make it arrive twice: the question "maybe it arrived" is not needed.
     */
    class Failed(val reason: String, val safeToRepeat: Boolean = false) : SendOutcome
}

/**
 * Sends what the user writes or picks to an instance. A text up to the service's limit goes as it is. A longer one has no limit on the phone:
 * it is put into the instance's folder as a text file and the instance gets one short message with the path (the service takes at most 20000 characters in a message).
 * [noteLongText] and [noteFile] make the message to the instance, in the language of the app.
 */
class ChatSend(
    private val client: ChannelClient,
    private val sftp: suspend () -> SftpClient?,
    private val noteLongText: (path: String, characters: Int) -> String,
    private val noteFile: (path: String, name: String) -> String,
    private val now: () -> Double = { System.currentTimeMillis() / 1000.0 },
    /** 0.9.5: when a send whose answer got lost is asked again by itself, with the same id (see [RepeatPolicy]). */
    private val repeat: RepeatPolicy = RepeatPolicy(),
) {
    suspend fun text(session: String, text: String, id: String): SendOutcome {
        val characters = text.codePointCount(0, text.length)
        val cancelled = cancelledByUser()
        if (characters <= MAX_MESSAGE_CHARS) return deliver(session, text, id, text, null, cancelled)
        val s = sftp() ?: return SendOutcome.Failed("nofiles")
        val folder = Transfer.instanceFolder(Transfer.home(s), session)
        Transfer.makeDirs(s, folder)
        val bytes = text.toByteArray(Charsets.UTF_8)
        // 0.9.5: the file is named after the id of the send: a second try of the same send ends at the same path, the message is the same text, the service knows the repeat (no cid_conflict)
        val path = when (val plan = LongText.plan(folder, id, bytes.size.toLong(), Transfer.list(s, folder))) {
            is LongText.Plan.Reuse -> plan.path
            is LongText.Plan.Upload -> try { Transfer.upload(s, BytesSource(bytes), folder, plan.name) } catch (e: TransferFailed) { return SendOutcome.Failed("file:" + e.what) }
        }
        return deliver(session, noteLongText(path, characters), id, text, null, cancelled)
    }

    /**
     * A picture or file for the instance. First through the channel service (it hands the file to Claude and keeps it for the chat); a service that does not know that
     * (404) gets the old way: the file goes into the instance's folder over SFTP and the instance is told the path.
     */
    suspend fun file(session: String, src: ByteSource, name: String, id: String, onProgress: (Long, Long) -> Unit = { _, _ -> }, mime: String = "application/octet-stream", caption: String = ""): SendOutcome {
        if (src.size == 0L) return SendOutcome.Failed("refused:empty") // the service would answer 400: an empty file is not sent
        val job = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
        val cancelled = { job?.isActive == false }
        // uploadResumable goes on after a cut line (a service with resumable files), a plain upload does not; a lost answer is asked again with the same id when the service can tell a repeat,
        // and "still running" for this id is asked again too.
        val up = repeat.run({ attemptOf(it.error) }, { client.cidCapable() }, cancelled) {
            client.uploadResumable(session, src, name, mime, onProgress, cancelled, pause = { repeat.sleep(RepeatPolicy.growing(it)) }, caption = caption, cid = id)
        }
        if (up.error == "cancelled") throw kotlinx.coroutines.CancellationException("upload cancelled")
        if (up.ok) {
            val f = up.file!!
            return SendOutcome.Sent(TextItem("f:" + f.id, now(), Sender.USER, f.name, Attachment(f.name, "", f.size, Way.UP, f.id, f.mime, caption.trim())))
        }
        if (!KanalFiles.unsupported(up)) return if (up.error == "read") SendOutcome.Failed("file:read") else failure(up.error)
        return fileViaFolder(session, src, name, id, caption, onProgress)
    }

    /** The old way, also for a service without a file route: into the instance's folder over SFTP, the instance gets the path. */
    suspend fun fileViaFolder(session: String, src: ByteSource, name: String, id: String, caption: String = "", onProgress: (Long, Long) -> Unit): SendOutcome {
        val s = sftp() ?: return SendOutcome.Failed("nofiles")
        val folder = Transfer.instanceFolder(Transfer.home(s), session)
        Transfer.makeDirs(s, folder)
        val wanted = Transfer.safeName(name)
        val path = try { Transfer.upload(s, src, folder, Transfer.freeName(s, folder, wanted), onProgress) } catch (e: TransferFailed) { return SendOutcome.Failed("file:" + e.what) }
        val shown = path.substringAfterLast('/')
        return deliver(session, noteFile(path, shown) + (if (caption.isBlank()) "" else "\n" + caption.trim()), id, shown, Attachment(shown, path, src.size, Way.UP, caption = caption.trim()), cancelledByUser())
    }

    private fun deliver(session: String, message: String, id: String, shown: String, att: Attachment?, cancelled: () -> Boolean): SendOutcome {
        // 0.9.5: the same id on every try; a repeat of a message that arrived is answered with the first answer (`duplicate`), which is a success like any other
        val r = repeat.run({ attemptOf(it.error) }, { client.cidCapable() }, cancelled) { client.message(session, message, id) }
        return if (r.ok) SendOutcome.Sent(TextItem(id, now(), Sender.USER, shown, att)) else failure(r.error)
    }

    private fun attemptOf(error: String?) = when (error) { "network" -> Attempt.LOST; "in_progress" -> Attempt.BUSY; else -> Attempt.FINAL }

    /** After the tries: a lost answer is safe to send again only if the service tells a repeat; "still running" means it has the id (so it can); a refusal (cid_conflict too) is not asked again. */
    private fun failure(error: String?): SendOutcome.Failed = when (error) {
        "network" -> SendOutcome.Failed("network", client.cidCapable() == true)
        "in_progress" -> SendOutcome.Failed("refused:in_progress", true)
        else -> SendOutcome.Failed("refused:$error")
    }

    private suspend fun cancelledByUser(): () -> Boolean { val job = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]; return { job?.isActive == false } }

    companion object {
        /** PROTOKOLL.md section 4: `text` (<= 20000). */
        const val MAX_MESSAGE_CHARS = 20_000
    }
}
