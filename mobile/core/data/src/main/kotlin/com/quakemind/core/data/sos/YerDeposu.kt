package com.quakemind.core.data.sos

import android.content.Context
import com.quakemind.core.model.SecilebilirYer
import com.quakemind.core.network.api.SosService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * GPS alınamazsa SOS için mahalle seçtirilir (G-09). Liste sunucudan (`/api/altlik/yerler`, ~60 KB)
 * bir kez alınır ve telefonda saklanır: bağlantı yokken de seçilebilsin. Liste yalnız harita
 * altlığı üretilmiş bölgeleri kapsar; ekranda öyle yazar.
 */
@Singleton
class YerDeposu @Inject constructor(
    @ApplicationContext private val context: Context,
    private val servis: SosService,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val dosya get() = File(context.filesDir, "secilebilir_yerler.json")
    private val seri = ListSerializer(SecilebilirYer.serializer())

    /** Önce sunucu; olmazsa telefondaki kopya. İkisi de yoksa boş liste ve [Yerler.kaynak] = YOK. */
    suspend fun yerler(): Yerler = withContext(Dispatchers.IO) {
        try {
            val liste = servis.places()
            if (liste.isNotEmpty()) {
                runCatching { dosya.writeText(json.encodeToString(seri, liste)) }
                return@withContext Yerler(liste, Yerler.Kaynak.SUNUCU)
            }
        } catch (_: Exception) {
            // bağlantı yok: telefondaki kopyaya düş
        }
        val kopya = runCatching { json.decodeFromString(seri, dosya.readText()) }.getOrNull().orEmpty()
        Yerler(kopya, if (kopya.isEmpty()) Yerler.Kaynak.YOK else Yerler.Kaynak.TELEFON)
    }
}

data class Yerler(val liste: List<SecilebilirYer>, val kaynak: Kaynak) {
    enum class Kaynak { SUNUCU, TELEFON, YOK }
}

/**
 * Web'deki `MahalleSecici` ile aynı kural: önce adı yazılanla başlayanlar, sonra adındaki başka bir
 * kelimesi yazılanla başlayanlar. Büyük/küçük ve Türkçe harf farkı yok sayılır ("cukur" → Çukur).
 */
fun yerAra(yerler: List<SecilebilirYer>, aranan: String, sinir: Int = 50): List<SecilebilirYer> {
    val q = aramaAnahtari(aranan)
    if (q.isEmpty()) return emptyList()
    val bastan = mutableListOf<SecilebilirYer>()
    val kelimeden = mutableListOf<SecilebilirYer>()
    for (yer in yerler) {
        val ad = aramaAnahtari(yer.ad)
        when {
            ad.startsWith(q) -> bastan += yer
            ad.split(' ', '-').drop(1).any { it.startsWith(q) } -> kelimeden += yer
        }
    }
    return (bastan.sortedBy { it.ad } + kelimeden.sortedBy { it.ad }).take(sinir)
}

/** Türkçe harf ve büyük/küçük farkını yok sayan arama anahtarı (il, mahalle aramaları). */
fun aramaAnahtariGenel(metin: String): String = aramaAnahtari(metin)

internal fun aramaAnahtari(metin: String): String {
    val kucuk = metin.replace('I', 'ı').replace('İ', 'i').lowercase(Locale.forLanguageTag("tr-TR"))
        .replace('ı', 'i').replace('ğ', 'g').replace('ü', 'u').replace('ş', 's').replace('ö', 'o').replace('ç', 'c')
    return Normalizer.normalize(kucuk, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .replace(Regex("\\s+"), " ").trim()
}
