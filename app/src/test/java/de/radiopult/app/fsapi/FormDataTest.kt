package de.radiopult.app.fsapi

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey

class FormDataTest {
    private val key = (KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair().public as RSAPublicKey)
        .let { "0${it.publicExponent.toString(16)}:${it.modulus.toString(16)}" }
    private val plain = mutableListOf<String>()
    private val encrypted = mutableListOf<String>()

    private fun send(
        key: String, data: String = "user=a&pass=secret", password: Boolean = true, allowed: Boolean = false, accepts: Boolean = true,
    ) = runBlocking {
        sendForm(data, password, allowed, { key }, { encrypted += it; accepts }, { plain += it; true })
    }

    @Test fun encryptsWhenTheRadioCan() {
        assertEquals(FormResult.SENT, send(key))
        assertTrue(encrypted.single().isNotEmpty() && "secret" !in encrypted.single())
        assertTrue(plain.isEmpty())
    }

    @Test fun neverSendsAPasswordInPlainTextUnasked() {
        assertEquals(FormResult.NEEDS_CONSENT, send(""))
        assertEquals(FormResult.NEEDS_CONSENT, send("nonsense"))
        assertEquals(FormResult.NEEDS_CONSENT, send(key, accepts = false))
        assertEquals(FormResult.NEEDS_CONSENT, send(key, data = "pass=" + "x".repeat(500)))
        assertTrue(plain.isEmpty())
    }

    @Test fun sendsPlainWithConsentOrWithoutAPassword() {
        assertEquals(FormResult.SENT, send("", allowed = true))
        assertEquals(FormResult.SENT, send("", password = false))
        assertEquals(2, plain.size)
    }

    @Test fun aConnectionErrorIsPassedOn() {
        assertThrows(IOException::class.java) {
            runBlocking { sendForm("pass=a", true, true, { key }, { throw IOException() }, { plain += it; true }) }
        }
        assertTrue(plain.isEmpty())
    }
}
