package de.radiopult.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import de.radiopult.app.Appearance
import de.radiopult.app.Brightness
import de.radiopult.app.Palette
import de.radiopult.app.R

@Composable
fun AppearanceDialog(settings: Appearance, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.appearance)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.colors), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    if (settings.dynamicAvailable) {
                        Option(R.string.system_colors, settings.palette == Palette.SYSTEM) { settings.select(Palette.SYSTEM) }
                    }
                    Option(R.string.ocean, settings.palette == Palette.OCEAN) { settings.select(Palette.OCEAN) }
                    Option(R.string.classic, settings.palette == Palette.CLASSIC) { settings.select(Palette.CLASSIC) }
                }
                Text(stringResource(R.string.brightness), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    Option(R.string.follow_system, settings.brightness == Brightness.SYSTEM) { settings.select(Brightness.SYSTEM) }
                    Option(R.string.theme_light, settings.brightness == Brightness.LIGHT) { settings.select(Brightness.LIGHT) }
                    Option(R.string.theme_dark, settings.brightness == Brightness.DARK) { settings.select(Brightness.DARK) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Option(label: Int, selected: Boolean, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = select),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, modifier = Modifier.padding(14.dp))
        Text(stringResource(label))
    }
}
