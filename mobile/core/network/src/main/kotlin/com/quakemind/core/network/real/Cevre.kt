package com.quakemind.core.network.real

import com.quakemind.core.model.Cevre
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.HasarBolgesi
import com.quakemind.core.model.KapaliYol
import com.quakemind.core.model.RotaAdimi
import com.quakemind.core.model.YurumeRotasi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/*
 * Tehlike katmanı (G-10) ve yürüme rotası (G-11). Sunucu: `uclar/afetzede_cevre.py`, `uclar/yerler.py`.
 */

interface CevreService {
    /** En çok 5 km; sunucu Türkiye kutusu dışını 422 ile reddeder. */
    suspend fun cevre(konum: GeoPoint, yaricapKm: Double = 3.0): Cevre

    /** Kendi yol ağımız. Bölgenin ağı yoksa ya da hedefe yol yoksa [BackendException] 404. */
    suspend fun yurumeRotasi(baslangic: GeoPoint, hedef: GeoPoint): YurumeRotasi

    /**
     * Yedek: dış servis (OSRM). Yalnız kullanıcı açıkça isterse; başlangıç ve hedef o servise gider.
     * İnternetsiz kipte 503 + `offlineFeature`.
     */
    suspend fun sokakRotasi(baslangic: GeoPoint, hedef: GeoPoint): YurumeRotasi
}

private fun JsonElement?.sayi(): Double? = (this as? JsonPrimitive)?.content?.toDoubleOrNull()
private fun JsonElement?.metin(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonElement?.nesne(): JsonObject? = this as? JsonObject
private fun JsonElement?.dizi(): List<JsonElement> = (this as? JsonArray).orEmpty()

/** `[a, b]` çiftlerinden nokta listesi. [lonOnce]: rota `[lon, lat]`, kapanma çizgisi `[lat, lon]`. */
internal fun noktalar(e: JsonElement?, lonOnce: Boolean): List<GeoPoint> = e.dizi().mapNotNull { p ->
    val c = p.dizi()
    val a = c.getOrNull(0).sayi() ?: return@mapNotNull null
    val b = c.getOrNull(1).sayi() ?: return@mapNotNull null
    if (lonOnce) GeoPoint(b, a) else GeoPoint(a, b)
}

fun cevreOku(o: JsonObject): Cevre {
    val kaynak = o["kaynak"].nesne()
    return Cevre(
        kapaliYollar = o["kapaliYollar"].dizi().mapNotNull { it.nesne() }.mapNotNull { k ->
            KapaliYol(
                id = k["id"].metin() ?: return@mapNotNull null,
                lat = k["lat"].sayi() ?: return@mapNotNull null,
                lon = k["lon"].sayi() ?: return@mapNotNull null,
                // Sunucu çizgiyi [enlem, boylam] yazar (web `haritaKatmanlari.ts` aynı okur).
                cizgi = noktalar(k["cizgi"], lonOnce = false).takeIf { it.size >= 2 }.orEmpty(),
            )
        },
        hasarBolgeleri = o["hasarBolgeleri"].dizi().mapNotNull { it.nesne() }.mapNotNull { h ->
            val kare = h["kare"].dizi().mapNotNull { it.sayi() }
            if (kare.size != 4) return@mapNotNull null
            val kaynaklar = h["kaynaklar"].nesne()
            HasarBolgesi(
                guney = kare[0], bati = kare[1], kuzey = kare[2], dogu = kare[3],
                sayi = h["sayi"].sayi()?.toInt() ?: 0,
                seviye = h["seviye"].sayi()?.toInt() ?: 1,
                uydu = kaynaklar?.get("uydu").sayi()?.toInt() ?: 0,
                fotograf = kaynaklar?.get("fotograf").sayi()?.toInt() ?: 0,
                metin = kaynaklar?.get("metin").sayi()?.toInt() ?: 0,
            )
        },
        kaynakKapaliYollar = kaynak?.get("kapaliYollar").metin().orEmpty(),
        kaynakHasarBolgeleri = kaynak?.get("hasarBolgeleri").metin().orEmpty(),
        uyari = kaynak?.get("uyari").metin().orEmpty(),
    )
}

fun yurumeRotasiOku(o: JsonObject, yedek: Boolean): YurumeRotasi {
    val koordinatlar = noktalar(o["koordinatlar"], lonOnce = true)
    if (koordinatlar.size < 2) throw IOException("Rota çizgisi yanıtta yok.")
    val uzunluk = o["uzunlukM"].sayi()?.toInt() ?: throw IOException("Rota uzunluğu yanıtta yok.")
    val kaynak = o["kaynak"]
    return YurumeRotasi(
        koordinatlar = koordinatlar,
        uzunlukM = uzunluk,
        yuruyusDk = o["yuruyusDk"].sayi()?.toInt() ?: maxOf(1, uzunluk / 80),
        adimlar = o["adimlar"].dizi().mapNotNull { it.nesne() }.map { a ->
            RotaAdimi(
                ad = a["ad"].metin().orEmpty(),
                uzunlukM = a["uzunlukM"].sayi()?.toInt() ?: 0,
                manevra = a["manevra"].metin() ?: "duz",
                yon = a["yon"].metin(),
            )
        },
        uyari = o["uyari"].metin().orEmpty(),
        kaynak = kaynak.metin() ?: kaynak.nesne()?.let { k ->
            "Kendi yol ağımız (OSM ${k["osm"].metin() ?: "?"}), hasar cezalı Dijkstra"
        }.orEmpty(),
        rotadaKapanma = (o["hasar"].nesne()?.get("rotadaKapanma") ?: o["kapanma"].nesne()?.get("rotada")).sayi()?.toInt() ?: 0,
        yedek = yedek,
    )
}

@Singleton
class BackendCevreService @Inject constructor(private val client: BackendClient) : CevreService {
    override suspend fun cevre(konum: GeoPoint, yaricapKm: Double): Cevre {
        val o = client.request("GET", "api/afetzede/cevre", params = mapOf(
            "lat" to konum.latitude.toString(),
            "lon" to konum.longitude.toString(),
            "yaricapKm" to yaricapKm.coerceIn(0.1, 5.0).toString(),
        )).obj() ?: throw IOException("Çevre yanıtı boş.")
        return cevreOku(o)
    }

    override suspend fun yurumeRotasi(baslangic: GeoPoint, hedef: GeoPoint): YurumeRotasi =
        yurumeRotasiOku(client.request("POST", "api/afetzede/rota", govde(baslangic, hedef)).obj() ?: throw IOException("Rota yanıtı boş."), yedek = false)

    override suspend fun sokakRotasi(baslangic: GeoPoint, hedef: GeoPoint): YurumeRotasi =
        yurumeRotasiOku(client.request("POST", "api/afetzede/sokak-rotasi", govde(baslangic, hedef)).obj() ?: throw IOException("Rota yanıtı boş."), yedek = true)

    private fun govde(b: GeoPoint, h: GeoPoint) = buildJsonObject {
        put("baslangicLat", b.latitude)
        put("baslangicLon", b.longitude)
        put("hedefLat", h.latitude)
        put("hedefLon", h.longitude)
    }
}
