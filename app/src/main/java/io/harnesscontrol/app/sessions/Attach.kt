package io.harnesscontrol.app.sessions

sealed interface AttachResult {
    data object Done : AttachResult

    /** The chat service cannot take a session on yet (the server part comes later). */
    data object NotAvailable : AttachResult
    class Failed(val code: String) : AttachResult
}

/**
 * "Attach to chat": makes a running session visible in the chat. This is only the interface; the channel service will implement it
 * ([UnavailableAttacher] until then, [FakeAttacher] in tests). No screen knows which one it has.
 */
interface ChatAttacher {
    suspend fun attach(session: DetectedSession): AttachResult
}

object UnavailableAttacher : ChatAttacher {
    override suspend fun attach(session: DetectedSession): AttachResult = AttachResult.NotAvailable
}

class FakeAttacher(private val result: AttachResult = AttachResult.Done) : ChatAttacher {
    val attached = mutableListOf<DetectedSession>()
    override suspend fun attach(session: DetectedSession): AttachResult { attached += session; return result }
}
