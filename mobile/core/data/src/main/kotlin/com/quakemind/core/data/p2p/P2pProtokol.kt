package com.quakemind.core.data.p2p

import com.quakemind.core.network.p2p.Duyuru
import com.quakemind.core.network.p2p.Zarf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * İki telefon karşılaşınca değiş-tokuş (taşımadan bağımsız; zarf biçimi sözleşmede, bu çerçeve
 * uygulamanın kendi iç protokolüdür ve sunucuya gitmez):
 *
 *  1. Her iki taraf `envanter` gönderir: bildiği son `mid`'ler ve duyuru `did`'leri.
 *  2. Karşının envanteri gelince onda olmayan zarflar (`ttl - 1` ile) ve duyurular `paket`
 *     mesajlarında gider; her mesaj [EN_COK_MESAJ_BAYT] altında.
 *  3. `bitti` ile taraf gönderecek şeyi kalmadığını söyler.
 *
 * Her mesaj tek JSON nesnesi, UTF-8. Bozuk mesaj yok sayılır; oturum sürer.
 */
class P2pOturumu(private val depo: P2pDeposu, private val pilDusuk: () -> Boolean) {
    var alinan = 0; private set
    var verilen = 0; private set
    var karsiBitti = false; private set

    suspend fun acilis(): ByteArray = buildJsonObject {
        put("t", "envanter"); put("v", 1)
        put("midler", JsonArray(depo.bilinenMidler().map(::JsonPrimitive)))
        put("duyurular", JsonArray(depo.yayilacakDuyurular().map { JsonPrimitive(it.did) }))
    }.toString().toByteArray(Charsets.UTF_8)

    /** Gelen mesaj → gönderilecek mesajlar. */
    suspend fun gelen(bayt: ByteArray): List<ByteArray> {
        if (bayt.size > EN_COK_MESAJ_BAYT) return emptyList()
        val o = runCatching { Json.parseToJsonElement(String(bayt, Charsets.UTF_8)) as? JsonObject }.getOrNull() ?: return emptyList()
        return when ((o["t"] as? JsonPrimitive)?.content) {
            "envanter" -> {
                val midler = (o["midler"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
                val didler = (o["duyurular"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
                val zarflar = depo.yayilacaklar(midler, pilDusuk(), sinir = KARSILASMA_SINIRI)
                val duyurular = depo.yayilacakDuyurular().filter { it.did !in didler }
                paketle(zarflar, duyurular) + bitti()
            }
            "paket" -> {
                for (e in (o["zarflar"] as? JsonArray).orEmpty()) {
                    val z = runCatching { Zarf.oku(e as JsonObject) }.getOrNull() ?: continue
                    if (depo.al(z) == AlmaSonucu.Alindi) alinan++
                }
                for (e in (o["duyurular"] as? JsonArray).orEmpty()) {
                    val d = runCatching { Duyuru.oku(e as JsonObject) }.getOrNull() ?: continue
                    depo.duyuruAl(d, "p2p")
                }
                emptyList()
            }
            "bitti" -> { karsiBitti = true; emptyList() }
            else -> emptyList()
        }
    }

    private suspend fun paketle(zarflar: List<Zarf>, duyurular: List<Duyuru>): List<ByteArray> {
        val cikti = mutableListOf<ByteArray>()
        var z = mutableListOf<JsonObject>()
        var d = mutableListOf<JsonObject>()
        var boyut = 0
        fun kapat() {
            if (z.isEmpty() && d.isEmpty()) return
            cikti += buildJsonObject {
                put("t", "paket"); put("zarflar", JsonArray(z)); put("duyurular", JsonArray(d))
            }.toString().toByteArray(Charsets.UTF_8)
            z = mutableListOf(); d = mutableListOf(); boyut = 0
        }
        for (x in zarflar) {
            val j = x.json(); val b = j.toString().length
            if (boyut + b > PAKET_HEDEF) kapat()
            z += j; boyut += b
            depo.iletildi(x.mid); verilen++
        }
        for (x in duyurular) {
            val j = x.json(); val b = j.toString().length * 2
            if (boyut + b > PAKET_HEDEF) kapat()
            d += j; boyut += b
        }
        kapat()
        return cikti
    }

    private fun bitti() = listOf(buildJsonObject { put("t", "bitti") }.toString().toByteArray(Charsets.UTF_8))

    companion object {
        /** Nearby BYTES yükü 32 KiB'tır; pay bırakılır. */
        const val EN_COK_MESAJ_BAYT = 30 * 1024
        private const val PAKET_HEDEF = 24 * 1024
        /** Bir karşılaşmada verilen en çok zarf (en yeni ve kendi zarfları önce). */
        const val KARSILASMA_SINIRI = 200
    }
}
