package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cross-platform End-to-End Encryption (E2EE) helper for KLYRO media files (photos, videos,
 * voice notes, and file attachments).
 *
 * Wire format (identical on Android & Windows):
 * - Media blob: [4B ASCII "KLY1"][12B IV][AES-256-GCM ciphertext + 16B tag]
 * - Per-device wrapped CEK map entry (`encKeys["${uid}__${deviceId}"]`):
 *   Map("epk" to Base64(ephemeral ECDH P-256 SPKI),
 *       "iv" to Base64(12B GCM IV),
 *       "wk" to Base64(AES-256-GCM(key=HKDF-SHA256(shared, salt=chatId, info="KLYRO-MEDIA-KEY-V1"), iv, CEK)))
 *
 * The server / storage host (Catbox / Firestore) only ever sees random encrypted ciphertext
 * and ECDH-wrapped keys; the plaintext media never leaves the sender's device unencrypted.
 */
object KlyroMediaCrypto {
    private const val PREFS_NAME = "klyro_e2ee_keystore_prefs"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_WRAPPED_PRIV = "wrapped_ecdh_priv_b64"
    private const val KEY_WRAPPED_PRIV_IV = "wrapped_ecdh_priv_iv_b64"
    private const val KEY_PUB_SPKI = "ecdh_pub_spki_b64"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_ALIAS = "klyro_e2ee_master_aes_key"

    private val MAGIC = byteArrayOf('K'.code.toByte(), 'L'.code.toByte(), 'Y'.code.toByte(), '1'.code.toByte())
    private val HKDF_INFO = "KLYRO-MEDIA-KEY-V1".toByteArray(StandardCharsets.UTF_8)
    private const val IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val CEK_LEN = 32
    const val ENC_VERSION = 1

    private val secureRandom = SecureRandom()

    data class WrappedKey(
        val epk: String,
        val iv: String,
        val wk: String
    ) {
        fun toMap(): Map<String, String> = mapOf("epk" to epk, "iv" to iv, "wk" to wk)
    }

    data class DeviceIdentity(
        val deviceId: String,
        val publicKeySpkiB64: String
    )

    @Volatile
    private var cachedIdentity: DeviceIdentity? = null

    @Volatile
    private var cachedPrivateKey: PrivateKey? = null

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(MASTER_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    /**
     * Ensures this Android device has a persistent ECDH P-256 keypair whose private key is
     * encrypted by the hardware-backed Android Keystore master key before being saved locally.
     */
    @Synchronized
    fun ensureDeviceIdentity(context: Context): DeviceIdentity {
        cachedIdentity?.let { if (cachedPrivateKey != null) return it }

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedDeviceId = prefs.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
        val storedPub = prefs.getString(KEY_PUB_SPKI, null)?.takeIf { it.isNotBlank() }
        val storedPriv = prefs.getString(KEY_WRAPPED_PRIV, null)?.takeIf { it.isNotBlank() }
        val storedIv = prefs.getString(KEY_WRAPPED_PRIV_IV, null)?.takeIf { it.isNotBlank() }

        if (storedDeviceId != null && storedPub != null && storedPriv != null && storedIv != null) {
            val loaded = runCatching {
                val master = getOrCreateMasterKey()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                val iv = Base64.decode(storedIv, Base64.NO_WRAP)
                cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(GCM_TAG_BITS, iv))
                val pkcs8 = cipher.doFinal(Base64.decode(storedPriv, Base64.NO_WRAP))
                val priv = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
                cachedPrivateKey = priv
                DeviceIdentity(storedDeviceId, storedPub).also { cachedIdentity = it }
            }.getOrNull()
            if (loaded != null) return loaded
        }

        // Generate a fresh ECDH P-256 identity keypair for this device.
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val kp = kpg.generateKeyPair()
        val pubB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)

        val master = getOrCreateMasterKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, master)
        val wrappedPriv = cipher.doFinal(kp.private.encoded)
        val wrapIv = cipher.iv

        val deviceId = storedDeviceId ?: buildDeviceId()
        prefs.edit()
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_PUB_SPKI, pubB64)
            .putString(KEY_WRAPPED_PRIV, Base64.encodeToString(wrappedPriv, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_PRIV_IV, Base64.encodeToString(wrapIv, Base64.NO_WRAP))
            .apply()

        cachedPrivateKey = kp.private
        return DeviceIdentity(deviceId, pubB64).also { cachedIdentity = it }
    }

    private fun buildDeviceId(): String {
        val bytes = ByteArray(9)
        secureRandom.nextBytes(bytes)
        val raw = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return "and_$raw"
    }

    fun generateContentKey(): ByteArray {
        val key = ByteArray(CEK_LEN)
        secureRandom.nextBytes(key)
        return key
    }

    /**
     * Encrypts plaintext media bytes with AES-256-GCM using the KLYRO `KLY1` wire format.
     */
    fun encryptBytes(plaintext: ByteArray, cek: ByteArray): ByteArray {
        require(cek.size == CEK_LEN) { "CEK must be 32 bytes" }
        val iv = ByteArray(IV_LEN)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = cipher.doFinal(plaintext)

        val out = ByteArrayOutputStream(MAGIC.size + iv.size + ct.size)
        out.write(MAGIC)
        out.write(iv)
        out.write(ct)
        return out.toByteArray()
    }

    fun isEncryptedBlob(bytes: ByteArray): Boolean {
        if (bytes.size <= MAGIC.size + IV_LEN + 16) return false
        return bytes[0] == MAGIC[0] &&
            bytes[1] == MAGIC[1] &&
            bytes[2] == MAGIC[2] &&
            bytes[3] == MAGIC[3]
    }

    /**
     * Decrypts a `KLY1` encrypted media blob with the unwrapped 32-byte CEK.
     */
    fun decryptBytes(blob: ByteArray, cek: ByteArray): ByteArray {
        require(isEncryptedBlob(blob)) { "Invalid KLYRO encrypted media header" }
        require(cek.size == CEK_LEN) { "CEK must be 32 bytes" }
        val iv = blob.copyOfRange(MAGIC.size, MAGIC.size + IV_LEN)
        val ct = blob.copyOfRange(MAGIC.size + IV_LEN, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ct)
    }

    /**
     * Wraps the random CEK individually for every recipient (and sender) device public key.
     * Map key format: `"${uid}__${deviceId}"`.
     */
    fun wrapContentKeyForDevices(
        context: Context,
        chatId: String,
        cek: ByteArray,
        myUid: String,
        peerDevicePublicKeys: Map<String, Map<String, String>>
    ): Map<String, Map<String, String>> {
        val result = linkedMapOf<String, Map<String, String>>()
        val myIdentity = ensureDeviceIdentity(context)

        // Always wrap for sender's own current device so sender can decrypt their own sent media.
        wrapForSinglePublicKey(chatId, cek, myIdentity.publicKeySpkiB64)?.let { wrapped ->
            result["${myUid}__${myIdentity.deviceId}"] = wrapped.toMap()
        }

        // Wrap for every known device of every member (including sender's other devices like Windows).
        for ((uid, deviceMap) in peerDevicePublicKeys) {
            if (uid.isBlank()) continue
            for ((deviceId, spkiB64) in deviceMap) {
                if (deviceId.isBlank() || spkiB64.isBlank()) continue
                val mapKey = "${uid}__${deviceId}"
                if (result.containsKey(mapKey)) continue
                wrapForSinglePublicKey(chatId, cek, spkiB64)?.let { wrapped ->
                    result[mapKey] = wrapped.toMap()
                }
            }
        }
        return result
    }

    private fun wrapForSinglePublicKey(
        chatId: String,
        cek: ByteArray,
        recipientSpkiB64: String
    ): WrappedKey? = runCatching {
        val recipientPub = decodePublicKey(recipientSpkiB64)
        val ephGen = KeyPairGenerator.getInstance("EC")
        ephGen.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val ephPair = ephGen.generateKeyPair()

        val shared = ecdhSharedSecret(ephPair.private, recipientPub)
        val kek = hkdfSha256(shared, chatId.toByteArray(StandardCharsets.UTF_8), HKDF_INFO, 32)

        val iv = ByteArray(IV_LEN)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val wk = cipher.doFinal(cek)

        WrappedKey(
            epk = Base64.encodeToString(ephPair.public.encoded, Base64.NO_WRAP),
            iv = Base64.encodeToString(iv, Base64.NO_WRAP),
            wk = Base64.encodeToString(wk, Base64.NO_WRAP)
        )
    }.getOrNull()

    /**
     * Attempts to unwrap the CEK for this device from a message's `encKeys` map.
     * Returns null if this device is not authorized to decrypt the message.
     */
    fun unwrapContentKey(
        context: Context,
        chatId: String,
        myUid: String,
        encKeys: Map<String, Map<String, String>>
    ): ByteArray? = runCatching {
        val identity = ensureDeviceIdentity(context)
        val priv = cachedPrivateKey ?: return null
        val entry = encKeys["${myUid}__${identity.deviceId}"] ?: return null
        val epkB64 = entry["epk"] ?: return null
        val ivB64 = entry["iv"] ?: return null
        val wkB64 = entry["wk"] ?: return null

        val ephPub = decodePublicKey(epkB64)
        val shared = ecdhSharedSecret(priv, ephPub)
        val kek = hkdfSha256(shared, chatId.toByteArray(StandardCharsets.UTF_8), HKDF_INFO, 32)

        val iv = Base64.decode(ivB64, Base64.NO_WRAP)
        val wk = Base64.decode(wkB64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.doFinal(wk)
    }.getOrNull()

    private fun decodePublicKey(spkiB64: String): PublicKey {
        val bytes = Base64.decode(spkiB64, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    private fun ecdhSharedSecret(privateKey: PrivateKey, publicKey: PublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privateKey)
        ka.doPhase(publicKey, true)
        return ka.generateSecret()
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(actualSalt, "HmacSHA256"))
        val prk = prkMac.doFinal(ikm)

        val out = ByteArrayOutputStream(length)
        var t = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val take = minOf(t.size, length - out.size())
            out.write(t, 0, take)
            counter++
        }
        return out.toByteArray()
    }
}
