package com.quakemind.core.network.sunucu

import android.content.Context
import com.quakemind.core.network.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bilinen sunucular ve hangisinin seçili olduğu (A-3). Canlı sunucu derlemedeki adrestir ve
 * silinemez; yerel sunucular QR ile eklenir. Seçim uygulama kapansa da kalır.
 */
@Singleton
class SunucuDeposu @Inject constructor(@ApplicationContext context: Context) : AktifSunucu {
    private val prefs = context.getSharedPreferences("quakemind_sunucular", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val seri = ListSerializer(SunucuProfili.serializer())

    val canli = SunucuProfili(
        id = SunucuProfili.CANLI_ID,
        ad = "Canlı sunucu",
        adresler = listOf(BuildConfig.API_BASE_URL.trimEnd('/') + "/"),
    )

    private val _yereller = MutableStateFlow(okuYereller())
    val yereller: StateFlow<List<SunucuProfili>> = _yereller.asStateFlow()

    private val _aktif = MutableStateFlow(bul(prefs.getString(AKTIF, null)) ?: canli)
    val aktif: StateFlow<SunucuProfili> = _aktif.asStateFlow()

    override fun aktifId(): String = _aktif.value.id

    fun bul(id: String?): SunucuProfili? = when (id) {
        null -> null
        canli.id -> canli
        else -> _yereller.value.firstOrNull { it.id == id }
    }

    /** QR'den gelen profili ekler; aynı CA zaten varsa adreslerini yeniler (laptopun IP'si değişmiş olabilir). */
    @Synchronized
    fun ekle(profil: SunucuProfili) {
        val eski = _yereller.value.firstOrNull { it.id == profil.id }
        val yeni = if (eski == null) profil else profil.copy(eklenme = eski.eklenme)
        yaz(_yereller.value.filterNot { it.id == profil.id } + yeni)
        if (_aktif.value.id == yeni.id) _aktif.value = yeni
    }

    @Synchronized
    fun sec(id: String) {
        val profil = bul(id) ?: return
        prefs.edit().putString(AKTIF, profil.id).apply()
        _aktif.value = profil
    }

    /** Yoklamada yanıt veren adres kaydedilir; sonraki istekler oraya gider. */
    @Synchronized
    fun adresSec(id: String, adres: String) {
        val liste = _yereller.value.map { if (it.id == id && adres in it.adresler) it.copy(seciliAdres = adres) else it }
        yaz(liste)
        if (_aktif.value.id == id) _aktif.value = liste.first { it.id == id }
    }

    @Synchronized
    fun sil(id: String) {
        if (id == canli.id) return
        yaz(_yereller.value.filterNot { it.id == id })
        if (_aktif.value.id == id) sec(canli.id)
    }

    private fun yaz(liste: List<SunucuProfili>) {
        prefs.edit().putString(YERELLER, json.encodeToString(seri, liste)).apply()
        _yereller.value = liste
    }

    private fun okuYereller(): List<SunucuProfili> =
        prefs.getString(YERELLER, null)?.let { runCatching { json.decodeFromString(seri, it) }.getOrNull() }.orEmpty()

    private companion object {
        const val AKTIF = "aktif"
        const val YERELLER = "yereller"
    }
}
