package io.harnesscontrol.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The picture of a bot: the one the owner chose; else the first letter of its name in a calm round field (look "Ruhe": no brand colours, one family of shapes).
 * [ring]: a gold ring round it, 2 dp with 3 dp air, inside the same [size] (a chat that waits for the owner).
 */
@Composable
fun BotAvatar(name: String, picture: ByteArray?, @Suppress("UNUSED_PARAMETER") tool: String, size: Int = 44, ring: Boolean = false) {
    if (!ring) return ProfileAvatar(name, picture, size)
    Box(Modifier.size(size.dp).border(2.dp, Hc.gold, CircleShape).padding(5.dp)) { ProfileAvatar(name, picture, size - 10) }
}
