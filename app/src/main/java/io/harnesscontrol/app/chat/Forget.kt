package io.harnesscontrol.app.chat

/** What the service is asked to forget when chats are removed for good: only the sessions it reported ended (a running or unknown one is never named). */
fun forgetTargets(sessions: Collection<String>, instances: Map<String, Instance>): List<String> = sessions.filter { instances[it]?.state == RunState.ENDED }

/** Sends one `forget` per target; every one is tried, a failure of any kind (refusal, no connection) is skipped. Returns how many the service accepted. */
fun forgetAll(targets: List<String>, send: (String) -> SendResult): Int = targets.count { s -> runCatching { send(s).ok }.getOrDefault(false) }
