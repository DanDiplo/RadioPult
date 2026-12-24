package de.radiopult.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import de.radiopult.app.RadioUi
import de.radiopult.app.readableLabel

/** Name of a station as shown to the user. The saved name and the one used for matching stay as the radio sent them. */
@Composable
internal fun stationLabel(s: RadioUi, name: String): String {
    if (!s.isDab) return name
    return remember(name) { readableLabel(name) }
}
