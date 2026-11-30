package com.quakemind.core.network.yerel

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** QR'dan seçilmiş, `/api/hazir`'a yanıt vermiş yerel sunucu. */
data class YerelSunucu(val adres: String, val caParmakIzi: String)

/**
 * Uygulamanın hangi sunucuyla konuştuğu: null = canlı sunucu (derleme anındaki
 * `BuildConfig.API_BASE_URL`), değilse yerel sunucu. Seçim cihazda kalır;
 * uygulama yeniden açılınca aynı sunucuyla devam eder.
 */
@Singleton
class SunucuSecimi @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("quakemind_sunucu_secimi", Context.MODE_PRIVATE)
    private val _secili = MutableStateFlow(oku())
    val secili: StateFlow<YerelSunucu?> = _secili.asStateFlow()

    fun yerel(): YerelSunucu? = _secili.value

    fun sec(sunucu: YerelSunucu) {
        prefs.edit().putString("adres", sunucu.adres).putString("ca", sunucu.caParmakIzi).commit()
        _secili.value = sunucu
    }

    fun canliyaDon() {
        prefs.edit().clear().commit()
        _secili.value = null
    }

    private fun oku(): YerelSunucu? {
        val adres = prefs.getString("adres", null) ?: return null
        val ca = prefs.getString("ca", null) ?: return null
        return YerelSunucu(adres, ca)
    }
}
