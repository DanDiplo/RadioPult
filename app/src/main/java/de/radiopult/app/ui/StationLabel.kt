package de.radiopult.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import de.radiopult.app.Appearance
import de.radiopult.app.BroadcasterLogos
import de.radiopult.app.RadioUi

/** Name of a station as shown to the user. The saved name and the one used for matching stay as the radio sent them. */
@Composable
internal fun stationLabel(s: RadioUi, name: String): String {
    if (!s.isDab) return name
    val index = BroadcasterLogos.index
    return remember(name, index) { index.displayName(name) }
}

@Composable
internal fun LoadStationNames(s: RadioUi, settings: Appearance) {
    val context = LocalContext.current
    LaunchedEffect(s.isDab, settings.broadcasterLogos) {
        if (!settings.broadcasterLogos) BroadcasterLogos.clear() else if (s.isDab) BroadcasterLogos.prepare(context)
    }
}
