package de.radiopult.app.fsapi

import java.security.GeneralSecurityException

internal enum class FormResult { SENT, REJECTED, NEEDS_CONSENT }

/**
 * Send the entries of a form, encrypted if the radio can do that. Entries with a password are only sent unencrypted if
 * [plainAllowed], as anybody in the same Wi-Fi could read them. A connection error is not a reason to try without
 * encryption, so it is passed on.
 */
internal suspend fun sendForm(
    data: String,
    hasPassword: Boolean,
    plainAllowed: Boolean,
    publicKey: suspend () -> String,
    sendEncrypted: suspend (String) -> Boolean,
    sendPlain: suspend (String) -> Boolean,
): FormResult {
    val key = publicKey()
    val encrypted = if (key.isEmpty()) null else try {
        RadioSetup.encrypt(key, data)
    } catch (ignored: FsApiException) {
        null // not a key we understand
    } catch (ignored: GeneralSecurityException) {
        null // for example too long for this key
    }
    return when {
        encrypted != null && sendEncrypted(encrypted) -> FormResult.SENT
        hasPassword && !plainAllowed -> FormResult.NEEDS_CONSENT
        sendPlain(data) -> FormResult.SENT
        else -> FormResult.REJECTED
    }
}
