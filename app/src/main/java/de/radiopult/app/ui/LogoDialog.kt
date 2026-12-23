package de.radiopult.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.radiopult.app.Artwork
import de.radiopult.app.ArtworkStore
import de.radiopult.app.LogoChoice
import de.radiopult.app.R
import de.radiopult.app.searchLogos
import de.radiopult.app.validStationQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LogoDialog(name: String, logo: Artwork.Logo, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var online by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(name.takeIf(::validStationQuery).orEmpty()) }
    var choices by remember { mutableStateOf<List<LogoChoice>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun save(image: Bitmap?) {
        busy = true
        scope.launch {
            try {
                ArtworkStore.save(context, logo, image)
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = R.string.logo_failed
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                val image = ArtworkStore.importImage(context, uri)
                if (image != null) save(image) else {
                    error = R.string.logo_failed
                    busy = false
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!online) {
                    Text(stringResource(R.string.logo_local))
                    TextButton(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(stringResource(R.string.logo_choose)) }
                    TextButton(onClick = { error = null; online = true }, enabled = !busy) { Text(stringResource(R.string.logo_search)) }
                    TextButton(onClick = { save(null) }, enabled = !busy) { Text(stringResource(R.string.logo_remove)) }
                } else {
                    Text(stringResource(R.string.logo_notice))
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it.take(80)
                            choices = emptyList()
                            error = null
                        },
                        singleLine = true,
                        enabled = !busy, label = { Text(stringResource(R.string.logo_query)) },
                    )
                    TextButton(
                        enabled = !busy && validStationQuery(query),
                        onClick = {
                            busy = true
                            choices = emptyList()
                            error = null
                            scope.launch {
                                try {
                                    choices = searchLogos(query)
                                    if (choices.isEmpty()) error = R.string.logo_empty
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    error = R.string.logo_unavailable
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) { Text(stringResource(R.string.search)) }
                    choices.forEach { choice ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !busy) { save(choice.image) },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Image(choice.image.asImageBitmap(), contentDescription = null, modifier = Modifier.size(56.dp))
                            Text(choice.name)
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
