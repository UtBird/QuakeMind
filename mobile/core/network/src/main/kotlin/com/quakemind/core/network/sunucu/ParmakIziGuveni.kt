package com.quakemind.core.network.sunucu

import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Yerel sunucu için güven (A-2): sunucunun gönderdiği zincirde SHA-256 parmak izi QR'dekiyle
 * aynı olan CA sertifikası aranır, zincir **yalnız o CA'ya** karşı standart PKIX doğrulamasıyla
 * (imza, süre, temel kısıtlar) denetlenir. Sistem CA'ları bu adreslere uygulanmaz; doğrulama
 * hiçbir durumda atlanmaz. Ad/IP uyumunu OkHttp'nin ana makine doğrulayıcısı denetler.
 *
 * CA'nın ad kısıtına güvenilmez: Java ve Android PKIX doğrulayıcısı güven çapasının kendi ad
 * kısıtını uygulamıyor (RFC 5280'de isteğe bağlı; `ParmakIziGuveniTest` ile ölçüldü). Bu yüzden
 * sunucu sertifikasının bütün adları ayrıca denetlenir: yalnız yerel ad ve özel ağ IP'si.
 */
class ParmakIziGuveni(caParmakIzi: String) : X509TrustManager {
    private val beklenen = caParmakIzi.uppercase()

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) throw CertificateException("Sunucu sertifika göndermedi.")
        val ca = chain.firstOrNull { parmakIzi(it) == beklenen && it.basicConstraints >= 0 }
            ?: throw CertificateException("Sunucunun sertifika otoritesi QR'dekiyle aynı değil. QR'i yeniden okutun.")
        val depo = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("quakemind-yerel-ca", ca)
        }
        val fabrika = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(depo) }
        val standart = fabrika.trustManagers.filterIsInstance<X509TrustManager>().first()
        standart.checkServerTrusted(chain, authType ?: "ECDHE_ECDSA")
        adlariDenetle(chain.first())
    }

    /** Yaprak sertifikanın SAN'larının hepsi yerel olmalı; SAN yoksa reddedilir (CN'e bakılmaz). */
    private fun adlariDenetle(yaprak: X509Certificate) {
        val adlar = yaprak.subjectAlternativeNames.orEmpty()
            .filter { (it[0] as? Int) in setOf(SAN_DNS, SAN_IP) }
            .map { it[1].toString() }
        if (adlar.isEmpty()) throw CertificateException("Sunucu sertifikasında ad yok.")
        val disari = adlar.filterNot { QrCozucu.yerelMi(it) }
        if (disari.isNotEmpty()) {
            throw CertificateException("Yerel sertifika yerel olmayan bir ad taşıyor: ${disari.first()}")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("İstemci sertifikası kabul edilmez.")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        private const val SAN_DNS = 2
        private const val SAN_IP = 7

        fun parmakIzi(sertifika: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(sertifika.encoded)
                .joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
    }
}
