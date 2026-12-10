package com.quakemind.core.data.p2p

import com.quakemind.core.database.dao.P2pDao
import com.quakemind.core.database.entity.P2pDuyuruEntity
import com.quakemind.core.database.entity.P2pZarfEntity
import com.quakemind.core.network.p2p.Duyuru
import com.quakemind.core.network.p2p.Imzaci
import com.quakemind.core.network.p2p.Zarf
import com.quakemind.core.network.p2p.ZarfHatasi
import com.quakemind.core.network.p2p.duyuruDogru
import com.quakemind.core.network.p2p.zarfDogrula
import com.quakemind.core.network.p2p.zarfOlustur
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** Gelen zarfın akıbeti (sözleşme §4). */
sealed interface AlmaSonucu {
    data object Alindi : AlmaSonucu
    /** Aynı `mid` zaten var; daha büyük `ttl` geldiyse saklanan güncellendi. */
    data object Tekrar : AlmaSonucu
    data class Red(val neden: String) : AlmaSonucu
    /** Cihaz başına saatte 20 zarf sınırı aşıldı; zarf atıldı. */
    data object Sinir : AlmaSonucu
}

/** Kendi zarfını üretmek için gereken sıra sayacı (cihazda kalıcı). */
fun interface SiraSayaci {
    fun sonraki(): Long
}

/**
 * Sakla-ilet (A-P2, A-P4, A-P5). Kurallar sözleşme §4'ten: doğrula sonra taşı; görülen `mid` en az
 * 72 saat tutulur; başka telefona verirken `ttl - 1`; ilk görülmeden 24 saat sonra yayılmaz (sunucuya
 * teslim sürer); `kid` başına saatte 20 zarf; pil düşükse yalnız kendi zarfı.
 */
@Singleton
class P2pDeposu internal constructor(
    private val dao: P2pDao,
    private val anahtarlar: P2pAnahtarKaynagi,
    private val imzaci: () -> Imzaci,
    private val sira: SiraSayaci,
    private val saat: () -> Long,
) {
    @Inject constructor(dao: P2pDao, anahtarlar: P2pAnahtarDeposu, cihaz: CihazAnahtari, sira: KaliciSira) :
        this(dao, anahtarlar, { cihaz }, sira, System::currentTimeMillis)

    fun kendiZarflari() = dao.kendiZarflari()
    fun tasinanSayisi() = dao.tasinanSayisi()
    fun duyurular() = dao.duyurular(saat())

    suspend fun al(z: Zarf): AlmaSonucu {
        try {
            zarfDogrula(z)
        } catch (e: ZarfHatasi) {
            return AlmaSonucu.Red(e.neden)
        }
        val simdi = saat()
        val var_ = dao.zarf(z.mid)
        if (var_ != null) {
            if (z.ttl > var_.ttl) dao.ttlYukselt(z.mid, z.metin(), z.ttl)
            return AlmaSonucu.Tekrar
        }
        if (dao.kidSayisi(z.kid, simdi - SAAT_MS) >= KID_SAATLIK_SINIR) return AlmaSonucu.Sinir
        dao.zarfEkle(
            P2pZarfEntity(
                mid = z.mid, kid = z.kid, tur = z.tur, json = z.metin(), ttl = z.ttl,
                ilkGorulme = simdi, kendi = false, durum = DURUM_TASINIYOR,
            ),
        )
        return AlmaSonucu.Alindi
    }

    /**
     * Karşı telefona verilecekler: onda olmayanlar, `ttl - 1` ile. `ttl == 0` olan zarf yalnız sunucuya
     * gider. [karsidakiler] karşı telefonun bildirdiği `mid`'ler.
     */
    suspend fun yayilacaklar(karsidakiler: Set<String>, pilDusuk: Boolean, sinir: Int = 50): List<Zarf> {
        val simdi = saat()
        return dao.yayilacaklar(simdi - YAYMA_SURESI_MS, pilDusuk, sinir * 2)
            .filter { it.mid !in karsidakiler }
            .take(sinir)
            .mapNotNull { e -> runCatching { Zarf.oku(e.json) }.getOrNull()?.let { it.copy(ttl = (e.ttl - 1).coerceAtLeast(0)) } }
    }

    suspend fun iletildi(mid: String) = dao.iletildi(mid)

    suspend fun bilinenMidler(sinir: Int = 500): List<String> = dao.midler(sinir)

    /**
     * Kendi SOS'undan zarf (A-P3, A-P7). Alıcı anahtarı yoksa null: telefon sunucuya hiç bağlanmamış
     * ve gömülü proje anahtarı yok. Aynı SOS için ikinci zarf üretilmez.
     */
    suspend fun kendiZarfi(tur: String, yukJson: String, sosYerelId: String? = null): Zarf? {
        if (sosYerelId != null) dao.sosunZarfi(sosYerelId)?.let { return Zarf.oku(it.json) }
        val alici = anahtarlar.alici() ?: return null
        val z = zarfOlustur(imzaci(), sira.sonraki(), tur, yukJson, alici, ilkTtl = ILK_TTL, olusma = saat())
        dao.zarfEkle(
            P2pZarfEntity(
                mid = z.mid, kid = z.kid, tur = z.tur, json = z.metin(), ttl = z.ttl, ilkGorulme = saat(),
                kendi = true, durum = DURUM_TASINIYOR, sosYerelId = sosYerelId,
            ),
        )
        return z
    }

    /** SOS doğrudan sunucuya gitti: zarf teslim edilmiş sayılır (yine de karşılaşılırsa yayılabilir). */
    suspend fun sosDogrudanGitti(sosYerelId: String) = dao.sosDogrudanGitti(sosYerelId)

    suspend fun teslimEdilecekler(sinir: Int = 50): List<Zarf> =
        dao.teslimEdilecekler(sinir).mapNotNull { runCatching { Zarf.oku(it.json) }.getOrNull() }

    /** Sunucunun yanıtı (sözleşme §5): kabul → bir daha gönderilmez; tekrar-dene → saklanır; red → yayılmaz. */
    suspend fun teslimSonucu(mid: String, sonuc: String, kayit: String?) {
        val durum = when (sonuc) {
            "kabul" -> DURUM_KABUL
            "red" -> DURUM_RED
            else -> DURUM_TEKRAR
        }
        dao.teslimSonucu(mid, durum, kayit, saat())
    }

    /** Duyuru: yalnız güvenilen duyuru anahtarıyla imzalıysa ve süresi geçmediyse saklanır. */
    suspend fun duyuruAl(d: Duyuru, kaynak: String): Boolean {
        val simdi = saat()
        if (d.son <= simdi) return false
        if (!duyuruDogru(d, anahtarlar.duyuruAnahtarlari())) return false
        dao.duyuruEkle(P2pDuyuruEntity(d.did, d.json().toString(), d.olusma, d.son, simdi, kaynak))
        return true
    }

    suspend fun yayilacakDuyurular(sinir: Int = 20): List<Duyuru> =
        dao.gecerliDuyurular(saat(), sinir).mapNotNull { e ->
            runCatching { Duyuru.oku(kotlinx.serialization.json.Json.parseToJsonElement(e.json) as kotlinx.serialization.json.JsonObject) }.getOrNull()
        }

    suspend fun sonSunucuDuyurusu(): Long = dao.sonSunucuDuyurusu() ?: 0L

    suspend fun buda() {
        val simdi = saat()
        dao.buda(simdi - SAKLAMA_MS)
        dao.duyuruBuda(simdi)
    }

    companion object {
        const val ILK_TTL = 8
        const val KID_SAATLIK_SINIR = 20
        const val SAAT_MS = 60L * 60 * 1000
        const val YAYMA_SURESI_MS = 24 * SAAT_MS
        const val SAKLAMA_MS = 72 * SAAT_MS
        const val DURUM_TASINIYOR = "tasiniyor"
        const val DURUM_TEKRAR = "tekrar"
        const val DURUM_KABUL = "kabul"
        const val DURUM_RED = "red"
    }
}

/** SOS kuyruğundaki istekten P2P yükü (sözleşme §3.3). Fotoğraf ve "güvendeyim" taşınmaz. */
fun sosYuku(
    lat: Double, lon: Double, oncelik: String, durumSecildi: Boolean, konumZamani: Long?, konumDogrulukM: Int?,
    metin: String?, kisiSayisi: Int?, ihtiyaclar: List<String>,
): String = buildJsonObject {
    put("lat", lat)
    put("lon", lon)
    konumZamani?.let { put("konumZamani", it) }
    konumDogrulukM?.let { put("konumDogrulukM", it) }
    put("oncelik", oncelik)
    metin?.trim()?.takeIf { it.isNotEmpty() }?.let { put("metin", it.take(500)) }
    kisiSayisi?.let { put("kisiSayisi", it.coerceIn(1, 500)) }
    if (ihtiyaclar.isNotEmpty()) put("ihtiyaclar", buildJsonArray { ihtiyaclar.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
    put("durumSecildi", durumSecildi)
}.toString()
