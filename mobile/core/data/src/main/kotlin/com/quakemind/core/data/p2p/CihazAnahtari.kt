package com.quakemind.core.data.p2p

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.quakemind.core.network.p2p.Imzaci
import com.quakemind.core.network.p2p.P256
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cihaz anahtarı (A-P6): P-256, Android Keystore'da üretilir, özel anahtar cihazdan çıkmaz.
 * `kid` = SHA-256(açık nokta) ilk 16 bayt (sözleşme §2).
 */
@Singleton
class CihazAnahtari @Inject constructor() : Imzaci {
    private val ks: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun ozel(): PrivateKey {
        (ks.getKey(TAKMA_AD, null) as? PrivateKey)?.let { return it }
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(TAKMA_AD, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
        }.generateKeyPair()
        return ks.getKey(TAKMA_AD, null) as PrivateKey
    }

    override val acikNokta: ByteArray
        get() {
            ozel()
            return P256.nokta(ks.getCertificate(TAKMA_AD).publicKey as ECPublicKey)
        }

    val kid: String get() = P256.kid(acikNokta)

    override fun imzala(metin: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run { initSign(ozel()); update(metin); sign() }

    private companion object {
        const val TAKMA_AD = "quakemind-p2p-cihaz-v1"
    }
}

/** `mid` sırası: cihazda kalıcı, her yeni zarfta +1 (sözleşme §3). */
@Singleton
class KaliciSira @Inject constructor(@ApplicationContext context: Context) : SiraSayaci {
    private val tercih = context.getSharedPreferences("p2p_sira", Context.MODE_PRIVATE)
    @Synchronized
    override fun sonraki(): Long {
        val n = tercih.getLong("sira", 0) + 1
        tercih.edit().putLong("sira", n).commit()
        return n
    }
}
