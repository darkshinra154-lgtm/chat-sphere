package com.example.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Real end-to-end encryption helper using standard Android cryptographic APIs:
 * - Identity keys stored inside AndroidKeyStore (ECDH P-256 / secp256r1) on API 31+
 * - Ephemeral-static ECDH key agreement + HKDF-SHA256 key derivation
 * - AES-256-GCM authenticated encryption
 *
 * Honest scope note: The server receives and stores only Base64 ciphertext envelopes
 * and public keys. Private keys never leave the device.
 */
object E2eeEngine {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val IDENTITY_ALIAS = "digital_e2ee_identity_p256"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private val random = SecureRandom()

    @Volatile
    private var cachedSoftwareKeyPair: KeyPair? = null

    private fun b64Encode(bytes: ByteArray): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            java.util.Base64.getEncoder().encodeToString(bytes)
        } else {
            runCatching {
                android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            }.getOrElse {
                encodeBase64Pure(bytes)
            }
        }

    private fun b64Decode(value: String): ByteArray =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            java.util.Base64.getDecoder().decode(value)
        } else {
            runCatching {
                android.util.Base64.decode(value, android.util.Base64.NO_WRAP)
            }.getOrElse {
                decodeBase64Pure(value)
            }
        }

    // Minimal RFC 4648 Base64 fallback for plain JVM unit tests where SDK_INT == 0
    private fun encodeBase64Pure(input: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder((input.size + 2) / 3 * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val b1 = if (i + 1 < input.size) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < input.size) input[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(alphabet[(triple ushr 18) and 0x3F])
            out.append(alphabet[(triple ushr 12) and 0x3F])
            out.append(if (i + 1 < input.size) alphabet[(triple ushr 6) and 0x3F] else '=')
            out.append(if (i + 2 < input.size) alphabet[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    private fun decodeBase64Pure(input: String): ByteArray {
        val clean = input.filter { it != '\n' && it != '\r' && it != ' ' }
        val table = IntArray(128) { -1 }
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".forEachIndexed { idx, ch ->
            table[ch.code] = idx
        }
        val out = ArrayList<Byte>(clean.length * 3 / 4)
        var i = 0
        while (i + 3 < clean.length) {
            val c0 = table[clean[i].code]
            val c1 = table[clean[i + 1].code]
            val c2 = if (clean[i + 2] == '=') -1 else table[clean[i + 2].code]
            val c3 = if (clean[i + 3] == '=') -1 else table[clean[i + 3].code]
            val triple = (c0 shl 18) or (c1 shl 12) or ((if (c2 >= 0) c2 else 0) shl 6) or (if (c3 >= 0) c3 else 0)
            out.add(((triple ushr 16) and 0xFF).toByte())
            if (c2 >= 0) out.add(((triple ushr 8) and 0xFF).toByte())
            if (c3 >= 0) out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }

    data class EncryptedEnvelope(
        val alg: String = "ECDH-P256+HKDF-SHA256+AES-256-GCM",
        val ephemeralPubKey: String,
        val iv: String,
        val ciphertext: String,
    ) {
        fun toJson(): String = JSONObject().apply {
            put("alg", alg)
            put("epk", ephemeralPubKey)
            put("iv", iv)
            put("ct", ciphertext)
        }.toString()

        companion object {
            fun fromJson(raw: String): EncryptedEnvelope? = runCatching {
                val obj = JSONObject(raw)
                EncryptedEnvelope(
                    alg = obj.optString("alg", "ECDH-P256+HKDF-SHA256+AES-256-GCM"),
                    ephemeralPubKey = obj.getString("epk"),
                    iv = obj.getString("iv"),
                    ciphertext = obj.getString("ct"),
                )
            }.getOrNull()
        }
    }

    fun ensureIdentityKeyPair(): Pair<PublicKey, PrivateKey> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existingPriv = keyStore.getKey(IDENTITY_ALIAS, null) as? PrivateKey
            val existingCert = keyStore.getCertificate(IDENTITY_ALIAS)
            if (existingPriv != null && existingCert != null) {
                return existingCert.publicKey to existingPriv
            }

            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                IDENTITY_ALIAS,
                KeyProperties.PURPOSE_AGREE_KEY,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            kpg.initialize(spec)
            val pair = kpg.generateKeyPair()
            return pair.public to pair.private
        }

        val fallback = cachedSoftwareKeyPair ?: synchronized(this) {
            cachedSoftwareKeyPair ?: KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"), random)
            }.generateKeyPair().also { cachedSoftwareKeyPair = it }
        }
        return fallback.public to fallback.private
    }

    fun getLocalPublicKeyBase64(): String = runCatching {
        val (pub, _) = ensureIdentityKeyPair()
        b64Encode(pub.encoded)
    }.getOrElse {
        val fallback = cachedSoftwareKeyPair ?: synchronized(this) {
            cachedSoftwareKeyPair ?: KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"), random)
            }.generateKeyPair().also { cachedSoftwareKeyPair = it }
        }
        b64Encode(fallback.public.encoded)
    }

    fun computeSafetyFingerprint(publicKeyBase64: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBase64.toByteArray(Charsets.UTF_8))
        val hex = digest.take(15).joinToString("") { "%02X".format(it) }
        return hex.chunked(5).joinToString("  ")
    }

    fun encryptForRecipient(plaintext: String, recipientPublicKeyBase64: String): EncryptedEnvelope {
        val keyFactory = KeyFactory.getInstance("EC")
        val recipientPub = keyFactory.generatePublic(X509EncodedKeySpec(b64Decode(recipientPublicKeyBase64)))

        val ephGen = KeyPairGenerator.getInstance("EC")
        ephGen.initialize(ECGenParameterSpec("secp256r1"), random)
        val ephPair = ephGen.generateKeyPair()

        val sharedSecret = deriveSharedSecret(ephPair.private, recipientPub)
        val aesKey = hkdfSha256(sharedSecret, info = "digital-e2ee-v1".toByteArray(Charsets.UTF_8), length = 32)

        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        return EncryptedEnvelope(
            ephemeralPubKey = b64Encode(ephPair.public.encoded),
            iv = b64Encode(iv),
            ciphertext = b64Encode(ct),
        )
    }

    fun decryptEnvelope(envelope: EncryptedEnvelope, recipientPrivateKey: PrivateKey): String {
        val keyFactory = KeyFactory.getInstance("EC")
        val ephPub = keyFactory.generatePublic(X509EncodedKeySpec(b64Decode(envelope.ephemeralPubKey)))
        val sharedSecret = deriveSharedSecret(recipientPrivateKey, ephPub)
        val aesKey = hkdfSha256(sharedSecret, info = "digital-e2ee-v1".toByteArray(Charsets.UTF_8), length = 32)

        val iv = b64Decode(envelope.iv)
        val ct = b64Decode(envelope.ciphertext)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    private fun deriveSharedSecret(privateKey: PrivateKey, peerPublicKey: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublicKey, true)
        return agreement.generateSecret()
    }

    private fun hkdfSha256(ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
        val zeroSalt = ByteArray(32)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(zeroSalt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        mac.update(info)
        mac.update(0x01.toByte())
        return mac.doFinal().copyOf(length)
    }
}
