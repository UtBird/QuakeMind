package com.quakemind.core.network.yerel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI

/**
 * Konsolun "Telefon bağlantısı" ekranındaki QR (J-196, G-16). Sözleşme:
 * `mobile/docs/BACKEND_INTEGRATION.md` "Yerel sunucu".
 *
 * ```
 * {"tur":"quakemind-sunucu","s":1,"adresler":["https://10.42.0.1:8443/"],"ca":"84:A1:…:BE"}
 * ```
 *
 * QR parola ya da jeton taşımaz. Yalnız HTTPS ve yerel adres kabul edilir:
 * QR'i okutan kişi uygulamayı internetteki keyfi bir sunucuya yönlendiremez.
 */
data class QrSunucuBilgisi(
    val adresler: List<String>,
    val caParmakIzi: String,
)

class GecersizQrHatasi(message: String) : IllegalArgumentException(message)

object QrSunucuCozucu {
    const val TUR = "quakemind-sunucu"
    const val SURUM = 1
    private val PARMAK_IZI = Regex("^([0-9A-F]{2}:){31}[0-9A-F]{2}$")
    private val json = Json { ignoreUnknownKeys = true }

    fun coz(metin: String): QrSunucuBilgisi {
        val kok = runCatching { json.parseToJsonElement(metin.trim()) }.getOrNull() as? JsonObject
            ?: throw GecersizQrHatasi("Bu bir QuakeMind sunucu QR'ı değil.")
        if ((kok["tur"] as? JsonPrimitive)?.contentOrNull != TUR) {
            throw GecersizQrHatasi("Bu bir QuakeMind sunucu QR'ı değil.")
        }
        if ((kok["s"] as? JsonPrimitive)?.intOrNull != SURUM) {
            throw GecersizQrHatasi("QR sürümü desteklenmiyor; uygulamayı güncelleyin.")
        }
        val ca = (kok["ca"] as? JsonPrimitive)?.contentOrNull?.uppercase()
            ?: throw GecersizQrHatasi("Sunucu HTTPS ile açılmamış (QR'da sertifika yok). Laptopta ./start.sh --internetsiz kullanın.")
        if (!PARMAK_IZI.matches(ca)) throw GecersizQrHatasi("QR'daki sertifika parmak izi bozuk.")
        val adresler = (kok["adresler"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .mapNotNull(::adresiDuzelt)
            .distinct()
        if (adresler.isEmpty()) throw GecersizQrHatasi("QR'da kullanılabilir yerel adres yok.")
        return QrSunucuBilgisi(adresler, ca)
    }

    /** https + yerel ad/özel IP; kök yol. Uymayan adres atlanır. */
    internal fun adresiDuzelt(adres: String): String? {
        val uri = runCatching { URI(adres.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val host = uri.host ?: return null
        if (!yerelMi(host)) return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val konak = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "https://$konak$port/"
    }

    /** Sunucunun yerel CA'sının ad kısıtıyla aynı küme (backend/yerel_tls.py). */
    internal fun yerelMi(host: String): Boolean {
        val h = host.removePrefix("[").removeSuffix("]").lowercase()
        if (h == "localhost" || listOf(".local", ".lan", ".home.arpa", ".internal").any { h.endsWith(it) }) return true
        val dortlu = h.split('.').mapNotNull { it.toIntOrNull() }
        if (dortlu.size == 4 && h.count { it == '.' } == 3 && dortlu.all { it in 0..255 }) {
            val (a, b) = dortlu
            return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        if (h.contains(':')) {
            return h == "::1" || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe8") ||
                h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb")
        }
        return false
    }
}
