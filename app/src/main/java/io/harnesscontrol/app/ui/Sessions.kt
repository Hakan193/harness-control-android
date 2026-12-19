package io.harnesscontrol.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The open terminal lives here, not in the ViewModel: the foreground service keeps the process alive when the
 * screen is gone, and the session must survive that (a ViewModel is cleared when the activity finishes).
 */
object Sessions {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var live by mutableStateOf<LiveTerminal?>(null)
}
