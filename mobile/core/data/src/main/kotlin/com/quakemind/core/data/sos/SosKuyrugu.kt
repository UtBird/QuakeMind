package com.quakemind.core.data.sos

import com.quakemind.core.data.repository.SessionRepository
import com.quakemind.core.database.dao.SosDao
import com.quakemind.core.database.entity.SosEntity
import com.quakemind.core.model.SosIstegi
import com.quakemind.core.model.SosKaydi
import com.quakemind.core.model.SosKuyrukDurumu
import com.quakemind.core.network.api.SosService
import com.quakemind.core.network.real.BackendException
import com.quakemind.core.network.real.userMessage
import com.quakemind.core.network.sunucu.AktifSunucu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Bir gönderme denemesinin sonucu: ne olduğu ve yeniden denenip denenmeyeceği. */
sealed interface SosDenemesi {
    data class Kabul(val kayit: SosKaydi) : SosDenemesi

    /** Geçici engel (bağlantı yok, sunucu meşgul, oturum yok): kayıt kuyrukta kalır. */
    data class Bekliyor(val kayit: SosKaydi, val neden: String) : SosDenemesi

    /** Sunucu kalıcı olarak reddetti; yeniden denenmez. */
    data class Red(val kayit: SosKaydi, val neden: String) : SosDenemesi
}

/** Hata → ne yapılacak. Saf işlev; birim testi `SosKuyruguTest`. */
internal enum class HataSinifi { TEKRAR_DENE, KALICI_RED }

internal fun hatayiSiniflandir(hata: Exception): Pair<HataSinifi, String> = when (hata) {
    is BackendException -> when {
        hata.passwordChangeRequired ->
            HataSinifi.TEKRAR_DENE to "Önce geçici şifreni değiştir; SOS ardından gönderilecek."
        hata.statusCode == 401 ->
            HataSinifi.TEKRAR_DENE to "Oturum gerekli; oturum açınca SOS gönderilecek."
        hata.statusCode == 408 || hata.statusCode == 425 || hata.statusCode == 429 ->
            HataSinifi.TEKRAR_DENE to "Sunucu şu an yoğun; SOS kısa süre sonra yeniden gönderilecek."
        hata.statusCode >= 500 ->
            HataSinifi.TEKRAR_DENE to "Sunucuya ulaşılamadı; bağlantı gelince yeniden gönderilecek."
        else -> HataSinifi.KALICI_RED to hata.userMessage().ifBlank { "Sunucu SOS'u kabul etmedi (HTTP ${hata.statusCode})." }
    }
    is IOException -> HataSinifi.TEKRAR_DENE to "Sunucuya ulaşılamadı; bağlantı gelince yeniden gönderilecek."
    else -> HataSinifi.KALICI_RED to (hata.message ?: "SOS gönderilemedi.")
}

/**
 * SOS kuyruğu (A-6, G-23). Basılan SOS **önce telefona yazılır**, sonra gönderilir: uygulama
 * kapansa, bağlantı kopsa da kaybolmaz. Anahtar basışta bir kez üretilir ve bütün denemelerde
 * aynıdır; sunucu aynı anahtarla ikinci kayıt açmaz. 72 saatte gönderilemeyen SOS artık gönderilmez
 * (eski bir konumla yanlış yere ekip gitmesin); ekranda öyle yazar.
 *
 * Web karşılığı: `konsol/src/afetzede/sosKuyrugu.ts`.
 */
@Singleton
class SosKuyrugu @Inject constructor(
    private val dao: SosDao,
    private val servis: SosService,
    private val oturum: SessionRepository,
    private val sunucu: AktifSunucu,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private var saat: () -> Long = System::currentTimeMillis
    private var anahtarUret: () -> String = { "sos-" + UUID.randomUUID() }

    internal constructor(
        dao: SosDao,
        servis: SosService,
        oturum: SessionRepository,
        sunucu: AktifSunucu,
        saat: () -> Long,
        anahtarUret: () -> String,
    ) : this(dao, servis, oturum, sunucu) {
        this.saat = saat
        this.anahtarUret = anahtarUret
    }

    /** Oturumdaki hesabın son 20 SOS'u, yeniden eskiye. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun izle(): Flow<List<SosKaydi>> = oturum.session()
        .map { it.userId }
        .distinctUntilChanged()
        .flatMapLatest { kimlik ->
            if (kimlik.isBlank()) flowOf(emptyList()) else dao.izle(sunucu.aktifId(), kimlik).map { liste -> liste.map(::modele) }
        }

    /** SOS basıldı: kaydet ve hemen bir kez dene. Oturum yoksa kaydedilmez (hangi hesaba ait bilinmez). */
    suspend fun bas(istek: SosIstegi): SosDenemesi {
        val kullanici = oturum.currentSession()?.userId.orEmpty()
        require(kullanici.isNotBlank()) { "SOS için önce oturum açılmalı (misafir giriş yeterli)." }
        val simdi = saat()
        val kayit = SosEntity(
            yerelId = UUID.randomUUID().toString(),
            anahtar = anahtarUret(),
            kullaniciId = kullanici,
            govde = json.encodeToString(SosIstegi.serializer(), istek),
            durum = SosKuyrukDurumu.GONDERILIYOR.name,
            olusturma = simdi,
            guncelleme = simdi,
            deneme = 0,
            sunucu = sunucu.aktifId(),
        )
        dao.ekle(kayit)
        return gonder(kayit, kullanici)
    }

    /**
     * Bekleyenleri sırayla gönderir (işçi ve bağlantı geri gelince ekran çağırır). Döner: hâlâ
     * yeniden denenecek kayıt var mı. Aynı kaydı iki gönderici almaz (`SosDao.sahiplen`).
     */
    suspend fun bekleyenleriGonder(): Boolean {
        val simdi = saat()
        dao.takilanlariCoz(esik = simdi - TAKILMA_MS, zaman = simdi)
        dao.eskileriKapat(esik = simdi - OMUR_MS, zaman = simdi)
        dao.buda(esik = simdi - BUDAMA_MS)
        val kullanici = oturum.currentSession()?.userId.orEmpty()
        var kalan = false
        val baskaHesabin = mutableListOf<SosEntity>()
        while (true) {
            val kayit = dao.bekleyeniSahiplen(saat()) ?: break
            if (kayit.kullaniciId != kullanici || kayit.sunucu != sunucu.aktifId()) {
                baskaHesabin += kayit
                continue
            }
            val sonuc = gonder(kayit, kullanici)
            if (sonuc is SosDenemesi.Bekliyor) {
                kalan = true
                break // bağlantı yoksa sıradakiler de gidemez; işçi sonra yeniden dener
            }
        }
        // Başka hesapla basılmış SOS beklemeye döner; o hesap oturum açınca gider.
        for (kayit in baskaHesabin) {
            dao.guncelle(
                kayit.yerelId, SosKuyrukDurumu.BEKLIYOR.name, kayit.deneme, null, false,
                "Bu SOS başka bir hesapla ya da başka sunucuda basıldı; o sunucu ve hesapla oturum açınca gönderilecek.", saat(),
            )
        }
        return kalan || dao.bekleyenler(sinir = 1).any { it.kullaniciId == kullanici && it.sunucu == sunucu.aktifId() }
    }

    /** Afetzede vazgeçti: gönderilmemiş kaydı siler. Gönderilmiş SOS sunucuda kalır. */
    suspend fun sil(yerelId: String): Boolean = dao.sil(yerelId) == 1

    private suspend fun gonder(kayit: SosEntity, kullanici: String): SosDenemesi {
        val deneme = kayit.deneme + 1
        val istek = json.decodeFromString(SosIstegi.serializer(), kayit.govde)
        return try {
            val yanit = servis.send(istek, kayit.anahtar)
            dao.guncelle(kayit.yerelId, SosKuyrukDurumu.GONDERILDI.name, deneme, yanit.id, yanit.guncellendi, null, saat())
            SosDenemesi.Kabul(modele(dao.bul(kayit.yerelId) ?: kayit))
        } catch (iptal: CancellationException) {
            dao.guncelle(kayit.yerelId, SosKuyrukDurumu.BEKLIYOR.name, kayit.deneme, null, false, kayit.hata, saat())
            throw iptal
        } catch (hata: Exception) {
            val (sinif, neden) = hatayiSiniflandir(hata)
            val durum = if (sinif == HataSinifi.TEKRAR_DENE) SosKuyrukDurumu.BEKLIYOR else SosKuyrukDurumu.REDDEDILDI
            dao.guncelle(kayit.yerelId, durum.name, deneme, null, false, neden, saat())
            val guncel = modele(dao.bul(kayit.yerelId) ?: kayit)
            if (sinif == HataSinifi.TEKRAR_DENE) SosDenemesi.Bekliyor(guncel, neden) else SosDenemesi.Red(guncel, neden)
        }
    }

    private fun modele(e: SosEntity) = SosKaydi(
        yerelId = e.yerelId,
        anahtar = e.anahtar,
        istek = json.decodeFromString(SosIstegi.serializer(), e.govde),
        durum = runCatching { SosKuyrukDurumu.valueOf(e.durum) }.getOrDefault(SosKuyrukDurumu.BEKLIYOR),
        olusturma = e.olusturma,
        deneme = e.deneme,
        sunucuId = e.sunucuId,
        guncellendi = e.guncellendi,
        hata = e.hata,
    )

    companion object {
        /** Bu süreden eski SOS gönderilmez (web kuyruğuyla aynı). */
        const val OMUR_MS = 72L * 60 * 60 * 1000

        /** Gönderilirken uygulama kapandıysa kayıt bu süre sonra kuyruğa döner (istek zaman aşımı 15 sn). */
        const val TAKILMA_MS = 3L * 60 * 1000
        const val BUDAMA_MS = 30L * 24 * 60 * 60 * 1000
    }
}
