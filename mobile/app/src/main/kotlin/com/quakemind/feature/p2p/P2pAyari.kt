package com.quakemind.feature.p2p

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** "Yakındaki telefonlarla SOS taşı" seçimi (A-P9). Varsayılan kapalı: izin ve pil kullanıcının kararı. */
@Singleton
class P2pAyari @Inject constructor(@ApplicationContext context: Context) {
    private val tercih = context.getSharedPreferences("p2p_ayar", Context.MODE_PRIVATE)
    private val _acik = MutableStateFlow(tercih.getBoolean("acik", false))
    val acik: StateFlow<Boolean> = _acik.asStateFlow()

    fun ayarla(acik: Boolean) {
        tercih.edit().putBoolean("acik", acik).apply()
        _acik.value = acik
    }
}
