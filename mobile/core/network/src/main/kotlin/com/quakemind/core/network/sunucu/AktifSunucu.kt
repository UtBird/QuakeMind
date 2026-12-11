package com.quakemind.core.network.sunucu

/** Kuyruklar yalnız bu kimliği bilir; testte sahtesi verilir. Gerçeği [SunucuDeposu]. */
fun interface AktifSunucu {
    fun aktifId(): String
}
