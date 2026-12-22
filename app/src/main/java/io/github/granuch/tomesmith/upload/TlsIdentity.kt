package io.github.granuch.tomesmith.upload

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.ProviderException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/**
 * Encrypts the connection. [fingerprint] is the SHA-256 of the certificate, by which the user can tell in the
 * browser that nobody sits in between.
 */
class TlsIdentity(val context: SSLContext, val fingerprint: String) {
    companion object {
        private const val STORE = "AndroidKeyStore"
        private const val ALIAS = "upload-tls"
        private const val DAY_MS = 24 * 60 * 60_000L

        /**
         * The key is made in the key store of Android and never leaves it. It stays the same, so that a browser
         * that has accepted it once recognizes the phone. Throws `GeneralSecurityException` when it cannot be used.
         */
        @Synchronized fun load(alias: String = ALIAS, now: Long = System.currentTimeMillis()): TlsIdentity = try {
            open(alias, now)
        } catch (e: GeneralSecurityException) {
            again(alias, now, e)
        } catch (e: ProviderException) {
            // The key store reports its own failures this way.
            again(alias, now, e)
        }

        /** A key that cannot be used any more is worth nothing, so a new one takes its place. */
        private fun again(alias: String, now: Long, reason: Exception): TlsIdentity {
            Log.w("TlsIdentity", "The key cannot be used, making a new one", reason)
            return try {
                KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(alias)
                open(alias, now)
            } catch (e: ProviderException) {
                throw GeneralSecurityException("The key store does not work", e)
            }
        }

        private fun open(alias: String, now: Long): TlsIdentity {
            val store = KeyStore.getInstance(STORE).apply { load(null) }
            val known = store.getCertificate(alias) as? X509Certificate
            if (known == null || known.notAfter.time < now + 30 * DAY_MS || known.notBefore.time > now) create(alias, now)
            val certificate = store.getCertificate(alias) as? X509Certificate
            val key = store.getKey(alias, null) as? PrivateKey
            if (certificate == null || key == null) throw GeneralSecurityException("The key is not there")
            val context = SSLContext.getInstance("TLS").apply { init(arrayOf(OnlyKey(key, certificate)), null, null) }
            return TlsIdentity(context, MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString(":") { "%02X".format(it) })
        }

        private fun create(alias: String, now: Long) {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                // The TLS engine hashes by itself in some versions, and then asks for a signature without a hash.
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setCertificateSubject(X500Principal("CN=Tomesmith"))
                .setCertificateNotBefore(Date(now - DAY_MS))
                .setCertificateNotAfter(Date(now + 800 * DAY_MS))
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply { initialize(spec) }.generateKeyPair()
        }
    }
}

/** Offers one key. The usual manager wants to copy keys into a store of its own, and this one cannot be copied. */
private class OnlyKey(private val key: PrivateKey, private val certificate: X509Certificate) : X509ExtendedKeyManager() {
    override fun getPrivateKey(alias: String?) = key
    override fun getCertificateChain(alias: String?) = arrayOf(certificate)
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(NAME)
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = NAME.takeIf { keyType == key.algorithm }
    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = chooseServerAlias(keyType, issuers, null)
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = null
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = null

    private companion object {
        const val NAME = "tls"
    }
}
