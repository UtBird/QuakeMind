package com.quakemind.core.network.sunucu

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.InetAddress
import java.net.URI

/**
 * Uygulamanın konuştuğu sunucu (A-3). Canlı sunucu sistem CA'larıyla doğrulanır; yerel sunucu
 * (laptop, `./start.sh --internetsiz`) QR'deki CA parmak iziyle ve yalnız QR'deki adreslerde.
 */
@Serializable
data class SunucuProfili(
    val id: String,
    val ad: String,
    val adresler: List<String>,
    /** Yerel CA'nın SHA-256 parmak izi (DER, büyük harf, `:` ayrımlı). Canlı sunucuda null. */
    val caParmakIzi: String? = null,
    /** Son yoklamada yanıt veren adres; yoksa listedeki ilk adres kullanılır. */
    val seciliAdres: String? = null,
    val eklenme: Long = 0,
) {
    val yerel: Boolean get() = caParmakIzi != null
    val tabanUrl: String get() = (seciliAdres?.takeIf { it in adresler } ?: adresler.first()).trimEnd('/') + "/"

    /** Konsoldaki parmak iziyle göz kararı karşılaştırma için ilk 4 bayt (G-7). */
    val kisaParmakIzi: String? get() = caParmakIzi?.split(':')?.take(4)?.joinToString(":")

    /** Oturum jetonlarının tutulduğu dosya: canlı sunucu eski adı korur (güncellemede oturum düşmesin). */
    val oturumDosyasi: String get() = if (id == CANLI_ID) "quakemind_backend_session" else "quakemind_backend_session_$id"

    companion object {
        const val CANLI_ID = "canli"
    }
}

/** QR okununca çıkan sonuç: profil ya da kullanıcıya gösterilecek ret nedeni. */
sealed interface QrSonucu {
    data class Gecerli(val profil: SunucuProfili) : QrSonucu
    data class Gecersiz(val neden: String) : QrSonucu
}

/**
 * Konsol **Profil › Telefon bağlantısı** QR'i (`GET /api/baglanti` → `qr`):
 * `{"tur":"quakemind-sunucu","s":1,"adresler":["https://192.168.137.1:8443/"],"ca":"84:A1:…"}`.
 * Sözleşme: `mobile/docs/BACKEND_INTEGRATION.md` "Yerel sunucu".
 *
 * Reddedilir: başka `tur`, bilinmeyen sürüm, `ca` yok (sunucu HTTP'de; telefon düz HTTP'ye
 * bağlanmaz), yerel olmayan adres (QR sahteciliğiyle internetteki bir adrese yönlendirme), yol ya
 * da kullanıcı bilgisi taşıyan adres.
 */
object QrCozucu {
    private val PARMAK_IZI = Regex("^([0-9A-F]{2}:){31}[0-9A-F]{2}$")
    private val YEREL_UZANTILAR = listOf(".local", ".lan", ".home.arpa", ".internal")
    private val IPV4 = Regex("""^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$""")
    const val EN_COK_ADRES = 4

    fun coz(metin: String, simdi: Long = System.currentTimeMillis()): QrSonucu {
        val kok = try {
            Json.parseToJsonElement(metin.trim()) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return QrSonucu.Gecersiz("Bu bir QuakeMind sunucu QR'i değil.")
        if ((kok["tur"] as? JsonPrimitive)?.content != "quakemind-sunucu") {
            return QrSonucu.Gecersiz("Bu bir QuakeMind sunucu QR'i değil.")
        }
        if ((kok["s"] as? JsonPrimitive)?.content != "1") {
            return QrSonucu.Gecersiz("QR'in sürümü bu uygulamadan yeni; uygulamayı güncelleyin.")
        }
        val ca = kok["ca"]
        if (ca == null || ca is JsonNull) {
            return QrSonucu.Gecersiz("Sunucu HTTPS'te değil. Laptopta `./start.sh --internetsiz` ile açılmalı.")
        }
        val parmakIzi = (ca as? JsonPrimitive)?.content?.uppercase().orEmpty()
        if (!PARMAK_IZI.matches(parmakIzi)) return QrSonucu.Gecersiz("QR'deki sertifika parmak izi okunamadı.")
        val ham = (kok["adresler"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        if (ham.isEmpty()) return QrSonucu.Gecersiz("QR'de sunucu adresi yok.")
        val adresler = ham.take(EN_COK_ADRES).map { adres ->
            adresiDenetle(adres) ?: return QrSonucu.Gecersiz("QR'deki adres yerel değil ya da geçersiz: $adres")
        }.distinct()
        return QrSonucu.Gecerli(
            SunucuProfili(
                id = "yerel-" + parmakIzi.replace(":", "").take(16).lowercase(),
                ad = "Yerel sunucu (laptop)",
                adresler = adresler,
                caParmakIzi = parmakIzi,
                eklenme = simdi,
            ),
        )
    }

    /** `https://<özel IP ya da yerel ad>[:port]/` → normalleştirilmiş adres; değilse null. */
    internal fun adresiDenetle(adres: String): String? {
        val uri = try { URI(adres.trim()) } catch (_: Exception) { return null }
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        if (!(uri.rawPath.isNullOrEmpty() || uri.rawPath == "/")) return null
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return null
        if (!yerelMi(host)) return null
        val port = if (uri.port == -1) "" else ":${uri.port}"
        val goster = if (':' in host) "[$host]" else host
        return "https://$goster$port/"
    }

    internal fun yerelMi(ad: String): Boolean {
        val host = ad.lowercase().trim()
        if (host == "localhost" || YEREL_UZANTILAR.any { host.endsWith(it) && host.length > it.length }) return true
        // Yalnız IP sabitleri: ad çözümlemesi (DNS) hiç yapılmaz.
        val ipv4 = IPV4.matches(host)
        val ipv6 = ':' in host && host.all { it.isDigit() || it == ':' || it == '.' || it in 'a'..'f' }
        if (!ipv4 && !ipv6) return false
        val ip = try { InetAddress.getByName(host) } catch (_: Exception) { return false }
        return ip.isSiteLocalAddress || ip.isLinkLocalAddress || ip.isLoopbackAddress ||
            (ip.address.size == 16 && (ip.address[0].toInt() and 0xFE) == 0xFC) // IPv6 ULA fc00::/7
    }
}
