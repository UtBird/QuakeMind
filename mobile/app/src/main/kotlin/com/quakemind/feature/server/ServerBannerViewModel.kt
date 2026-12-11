package com.quakemind.feature.server

import androidx.lifecycle.ViewModel
import com.quakemind.core.network.sunucu.SunucuDeposu
import com.quakemind.core.network.sunucu.SunucuProfili
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Seçili sunucu: yerel sunucudayken her ekranın üstünde şerit görünür (A-3). */
@HiltViewModel
class ServerBannerViewModel @Inject constructor(store: SunucuDeposu) : ViewModel() {
    val active: StateFlow<SunucuProfili> = store.aktif
}
