package io.harnesscontrol.app.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel

/**
 * How copying the server's output to the screen went. [endCause] is null if the channel just ended, otherwise class and
 * message of what closed it; [renderErrors] counts chunks the screen refused (the first one is in [firstRenderError]).
 * Class names and messages only, never the data, so this is safe to show.
 */
class PumpResult(val chunks: Int, val renderErrors: Int, val firstRenderError: String?, val endCause: String?)

private fun describe(e: Throwable) = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(160)}"

/**
 * Copies chunks from [source] to [sink] until the channel ends. A chunk that makes the screen throw is counted and skipped:
 * before, one such chunk ended the loop silently and the title said "connection ended" while the shell was alive and
 * nothing typed was ever shown again.
 */
suspend fun pumpOutput(source: ReceiveChannel<ByteArray>, sink: (ByteArray) -> Unit): PumpResult {
    var chunks = 0
    var errors = 0
    var first: String? = null
    val cause = try {
        for (chunk in source) {
            chunks++
            try {
                sink(chunk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errors++
                if (first == null) first = describe(e)
            }
        }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        describe(e)
    }
    return PumpResult(chunks, errors, first, cause)
}
