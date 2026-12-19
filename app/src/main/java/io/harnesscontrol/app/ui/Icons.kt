package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The icons of the app: one family, Material Symbols "Rounded" (Google, Apache License 2.0; in Compose as `androidx.compose.material.icons.rounded` of material-icons-extended). Always vectors,
 * never emoji or letters. One size and one line weight everywhere: [ICON] (24 dp); only glyphs inside a line of text or a small key (ticks, pin, keys of the terminal bar) are smaller, [ICON_SMALL].
 * The licence text is in the About dialog (R.string.about_licences).
 */
val ICON: Dp = 24.dp
val ICON_SMALL: Dp = 16.dp

/** A plain icon. [description] is what a screen reader says; null if the icon only decorates a text next to it. */
@Composable
fun HcIcon(icon: ImageVector, description: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = ICON) {
    Icon(icon, description, modifier.size(size), tint)
}

/** A touch target of 48 dp with an icon in the colour of the toolbar. */
@Composable
fun HcIconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = LocalContentColor.current) {
    IconButton(onClick, modifier.size(48.dp).semantics { contentDescription = description }, enabled = enabled) { HcIcon(icon, null, tint = tint) }
}

/** The arrow of the toolbar that goes back. */
val BackIcon: ImageVector get() = Icons.AutoMirrored.Rounded.ArrowBack
