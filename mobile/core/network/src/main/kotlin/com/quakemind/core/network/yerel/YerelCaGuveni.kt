package com.quakemind.core.network.yerel

import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** SHA-256 (DER), büyük harf onaltılık, `:` ayrımlı — sunucudaki `yerel_tls.parmak_izi` ile aynı biçim. */
fun parmakIzi(sertifika: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(sertifika.encoded)
        .joinToString(":") { "%02X".format(it) }

/**
 * Yalnız QR'daki parmak izine sahip yerel CA'ya güvenen doğrulayıcı (G-16).
 *
 * Sunucu zincirin sonunda CA'yı da gönderir (`backend/veri/tls/sunucu.crt` iki sertifika).
 * Zincirde parmak iziyle eşleşen CA aranır; bulunursa o CA'dan TEK kökle bir güven
 * deposu kurulur ve zincir platformun standart doğrulamasından geçer (imza, süre,
 * CA'nın ad kısıtı). Parmak izi tutmazsa ya da zincir doğrulanmazsa bağlantı reddedilir.
 * Sistem CA'ları bu doğrulayıcıda yoktur; canlı sunucu ayrı istemciyle, sistem CA'larıyla
 * kalır. Ana bilgisayar adı (IP, SAN) denetimini OkHttp ayrıca yapar.
 */
class YerelCaGuveni(private val beklenenParmakIzi: String) : X509TrustManager {

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) throw CertificateException("Sunucu sertifika zinciri göndermedi.")
        val ca = chain.firstOrNull { it.basicConstraints >= 0 && parmakIzi(it) == beklenenParmakIzi }
            ?: throw CertificateException(
                "Sunucunun sertifikası QR'daki yerel CA ile eşleşmiyor. Konsoldaki QR'ı yeniden okutun.",
            )
        dogrulayici(ca).checkServerTrusted(chain, authType)
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("İstemci sertifikası kullanılmıyor.")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    private fun dogrulayici(ca: X509Certificate): X509TrustManager {
        val depo = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("quakemind-yerel-ca", ca)
        }
        val fabrika = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        fabrika.init(depo)
        return fabrika.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    fun soketFabrikasi(): SSLSocketFactory =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@YerelCaGuveni), null) }.socketFactory
}
