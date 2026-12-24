package com.example

import com.example.crypto.E2eeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class E2eeEngineTest {

    @Test
    fun ecdhAesGcmRoundTripWorksAndProducesDistinctCiphertext() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val recipientPair = kpg.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(recipientPair.public.encoded)

        val secretMessage = "رسالة سرية مشفّرة من منصة ديجيتال 🔒"
        val env1 = E2eeEngine.encryptForRecipient(secretMessage, pubB64)
        val env2 = E2eeEngine.encryptForRecipient(secretMessage, pubB64)

        assertNotEquals(env1.ciphertext, env2.ciphertext)
        assertNotEquals(secretMessage, env1.ciphertext)

        val decrypted = E2eeEngine.decryptEnvelope(env1, recipientPair.private)
        assertEquals(secretMessage, decrypted)
    }

    @Test
    fun safetyFingerprintIsDeterministicAndGrouped() {
        val fp1 = E2eeEngine.computeSafetyFingerprint("SAMPLE_PUBLIC_KEY_ABC")
        val fp2 = E2eeEngine.computeSafetyFingerprint("SAMPLE_PUBLIC_KEY_ABC")
        assertEquals(fp1, fp2)
        assertTrue(fp1.contains("  "))
    }
}
