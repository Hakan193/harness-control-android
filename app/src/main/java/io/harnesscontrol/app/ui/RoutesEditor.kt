package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.HostKeyQuestion

/** The further ways of a server, one per line, in the order they are tried. [bad]: the text has a line that is no address (the save button is off then). */
@Composable
fun RoutesEditor(text: String, bad: Boolean, onChange: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            text, onChange, label = { Text(stringResource(R.string.routes_label)) }, modifier = Modifier.fillMaxWidth(), minLines = 2, isError = bad,
            supportingText = { Text(stringResource(if (bad) R.string.routes_bad else R.string.routes_hint)) },
        )
    }
}

/** Another way offers another host key: a warning with one button; the connection is not made whatever is tapped. */
@Composable
fun RouteMismatchDialog(q: HostKeyQuestion.RouteMismatch, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.hostkey_route_title), color = MaterialTheme.colorScheme.error) },
        text = { Text(stringResource(R.string.hostkey_route_text, "${q.host}:${q.port}") + "\n\n${q.offered.type}\n${q.offered.fingerprint}", style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { Button(onClick = onClose) { Text(stringResource(R.string.hostkey_stop)) } },
    )
}
