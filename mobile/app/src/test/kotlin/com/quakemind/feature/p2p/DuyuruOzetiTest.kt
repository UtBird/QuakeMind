package com.quakemind.feature.p2p

import org.junit.Assert.assertEquals
import org.junit.Test

class DuyuruOzetiTest {
    @Test
    fun saklanan_duyuru_okunur() {
        val j = """{"v":1,"did":"d1","tur":"duyuru","olusma":1796854569694,"son":1796861769694,"anahtar":"20261209-0022","kutu":null,"baslik":"Başlık","metin":"Metin","imza":"MEQ"}"""
        assertEquals(DuyuruOzeti("Başlık", "Metin", 1796861769694), duyuruOzeti(j))
    }
}
