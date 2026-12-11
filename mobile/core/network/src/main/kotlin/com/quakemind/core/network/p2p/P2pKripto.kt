package com.quakemind.core.network.p2p

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * P2P zarfı (A-P3, A-P7) — sözleşme `mobile/docs/P2P_SOZLESMESI.md`, Python karşılığı
 * `backend/p2p_zarf.py`. Hepsi standart Java kriptosu; Android'de de aynı sağlayıcılarla çalışır.
 * Uyum `backend/tests/veri/p2p_vektor.json` ile sınanır (P2pKriptoTest).
 */

const val P2P_SURUM = 1
const val EN_COK_TTL = 16
const val EN_COK_ZARF_BAYT = 4096
const val EN_COK_SIFRELI = 3000
private const val HKDF_BILGI = "quakemind-p2p-v1"

private val MID = Regex("^[A-Za-z0-9_-]{22}\\.[0-9]{1,12}$")
private val B64 = Regex("^[A-Za-z0-9_-]+$")
private val ANAHTAR_ID = Regex("^[a-z0-9-]{1,40}$")

class ZarfHatasi(val neden: String, ayrinti: String = "") : Exception(if (ayrinti.isEmpty()) neden else "$neden: $ayrinti")

object B64u {
    fun e(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun d(s: String): ByteArray {
        if (!B64.matches(s)) throw ZarfHatasi("bicim", "base64url degil")
        return try { Base64.getUrlDecoder().decode(s) } catch (e: IllegalArgumentException) { throw ZarfHatasi("bicim", "base64url") }
    }
}

object P256 {
    val parametreler: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }

    /** Sıkıştırılmamış X9.62 nokta (65 bayt) → açık anahtar. */
    fun acik(nokta: ByteArray): ECPublicKey {
        if (nokta.size != 65 || nokta[0] != 4.toByte()) throw ZarfHatasi("bicim", "acik anahtar 65 baytlik sikistirilmamis nokta olmali")
        val x = BigInteger(1, nokta.copyOfRange(1, 33))
        val y = BigInteger(1, nokta.copyOfRange(33, 65))
        return try {
            KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), parametreler)) as ECPublicKey
        } catch (e: Exception) {
            throw ZarfHatasi("bicim", "gecersiz egri noktasi")
        }
    }

    fun nokta(acik: ECPublicKey): ByteArray {
        fun b32(v: BigInteger): ByteArray {
            val b = v.toByteArray()
            return when {
                b.size == 32 -> b
                b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
                else -> ByteArray(32 - b.size) + b
            }
        }
        return byteArrayOf(4) + b32(acik.w.affineX) + b32(acik.w.affineY)
    }

    fun kid(nokta: ByteArray): String = B64u.e(MessageDigest.getInstance("SHA-256").digest(nokta).copyOf(16))

    fun imzaDogru(acik: ECPublicKey, metin: ByteArray, imzaB64: String): Boolean = try {
        Signature.getInstance("SHA256withECDSA").run { initVerify(acik); update(metin); verify(B64u.d(imzaB64)) }
    } catch (e: Exception) {
        false
    }
}

/** Zarfı imzalayan cihaz anahtarı. Telefonda Android Keystore'dadır, özel anahtar dışarı çıkmaz. */
interface Imzaci {
    /** Sıkıştırılmamış açık nokta, 65 bayt. */
    val acikNokta: ByteArray
    /** ECDSA-P256-SHA256, DER. */
    fun imzala(metin: ByteArray): ByteArray
}

/** Proje anahtarı (alıcı ya da duyuru): `GET /api/p2p/anahtarlar` biçimi. */
data class ProjeAnahtari(val id: String, val acik: String)

data class Zarf(
    val v: Int,
    val mid: String,
    val tur: String,
    val olusma: Long,
    val ilkTtl: Int,
    val ttl: Int,
    val pk: String,
    val anahtar: String,
    val epk: String,
    val nonce: String,
    val sifreli: String,
    val imza: String,
) {
    val kid: String get() = mid.substringBefore('.')
    val atlama: Int get() = ilkTtl - ttl

    fun json(): JsonObject = buildJsonObject {
        put("v", v); put("mid", mid); put("tur", tur); put("olusma", olusma); put("ilkTtl", ilkTtl); put("ttl", ttl)
        put("pk", pk); put("anahtar", anahtar); put("epk", epk); put("nonce", nonce); put("sifreli", sifreli); put("imza", imza)
    }

    fun metin(): String = json().toString()

    companion object {
        /** Biçimi tutmayan zarf için [ZarfHatasi]. İmza burada denetlenmez: [zarfDogrula]. */
        fun oku(o: JsonObject): Zarf {
            fun s(ad: String): String = (o[ad] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw ZarfHatasi("bicim", "eksik alan: $ad")
            fun t(ad: String): Long {
                val p = o[ad] as? JsonPrimitive ?: throw ZarfHatasi("bicim", "eksik alan: $ad")
                if (p.isString) throw ZarfHatasi("bicim", "$ad tamsayi olmali")
                return p.content.toLongOrNull() ?: throw ZarfHatasi("bicim", "$ad tamsayi olmali")
            }
            return Zarf(t("v").toInt(), s("mid"), s("tur"), t("olusma"), t("ilkTtl").toInt(), t("ttl").toInt(),
                s("pk"), s("anahtar"), s("epk"), s("nonce"), s("sifreli"), s("imza"))
        }

        fun oku(metin: String): Zarf = oku(
            runCatching { Json.parseToJsonElement(metin) as? JsonObject }.getOrNull() ?: throw ZarfHatasi("bicim", "zarf nesne degil"),
        )
    }
}

fun imzaMetni(z: Zarf): ByteArray = listOf(
    "QM-P2P-1", z.v.toString(), z.mid, z.tur, z.olusma.toString(), z.ilkTtl.toString(),
    z.pk, z.anahtar, z.epk, z.nonce, z.sifreli,
).joinToString("\n").toByteArray(Charsets.UTF_8)

fun cihazKayitMetni(kullaniciId: String, pk: String): ByteArray = "QM-P2P-CIHAZ-1\n$kullaniciId\n$pk".toByteArray(Charsets.UTF_8)

internal fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, uzunluk: Int = 32): ByteArray {
    val prk = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(salt, "HmacSHA256")); doFinal(ikm) }
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
    val out = java.io.ByteArrayOutputStream()
    var onceki = ByteArray(0)
    var i = 1
    while (out.size() < uzunluk) {
        mac.update(onceki); mac.update(info); mac.update(i.toByte())
        onceki = mac.doFinal()
        out.write(onceki)
        i++
    }
    return out.toByteArray().copyOf(uzunluk)
}

private fun anahtarTuret(paylasilan: ByteArray, epk: ByteArray, anahtarId: String): ByteArray =
    hkdf(paylasilan, epk, "$HKDF_BILGI|$anahtarId".toByteArray(Charsets.US_ASCII))

private val rastgele = SecureRandom()

/** Döner: (epk, nonce, sifreli), base64url. AAD = mid. */
fun sifrele(yukJson: String, alici: ProjeAnahtari, mid: String): Triple<String, String, String> {
    val uretec = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), rastgele) }
    val gecici = uretec.generateKeyPair()
    val epk = P256.nokta(gecici.public as ECPublicKey)
    val paylasilan = KeyAgreement.getInstance("ECDH").run {
        init(gecici.private); doPhase(P256.acik(B64u.d(alici.acik)), true); generateSecret()
    }
    val anahtar = anahtarTuret(paylasilan, epk, alici.id)
    val nonce = ByteArray(12).also(rastgele::nextBytes)
    val sifreli = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(anahtar, "AES"), GCMParameterSpec(128, nonce))
        updateAAD(mid.toByteArray(Charsets.US_ASCII))
        doFinal(yukJson.toByteArray(Charsets.UTF_8))
    }
    return Triple(B64u.e(epk), B64u.e(nonce), B64u.e(sifreli))
}

/** Yalnız sunucu ve testler açar; telefon başkasının zarfını açamaz (alıcı özel anahtarı yok). */
fun sifreCoz(z: Zarf, aliciOzel: PrivateKey): String {
    val epk = B64u.d(z.epk)
    val paylasilan = KeyAgreement.getInstance("ECDH").run { init(aliciOzel); doPhase(P256.acik(epk), true); generateSecret() }
    val anahtar = anahtarTuret(paylasilan, epk, z.anahtar)
    return try {
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(anahtar, "AES"), GCMParameterSpec(128, B64u.d(z.nonce)))
            updateAAD(z.mid.toByteArray(Charsets.US_ASCII))
            String(doFinal(B64u.d(z.sifreli)), Charsets.UTF_8)
        }
    } catch (e: javax.crypto.AEADBadTagException) {
        throw ZarfHatasi("sifre", "icerik acilamadi")
    }
}

/** Telefonun yeni zarfı (sözleşme §3). [yukJson] SOS ya da ihbar yükü (§3.3). */
fun zarfOlustur(
    imzaci: Imzaci,
    sira: Long,
    tur: String,
    yukJson: String,
    alici: ProjeAnahtari,
    ilkTtl: Int = 8,
    olusma: Long = System.currentTimeMillis(),
): Zarf {
    require(tur == "sos" || tur == "ihbar")
    require(ilkTtl in 1..EN_COK_TTL)
    val pk = imzaci.acikNokta
    val mid = "${P256.kid(pk)}.$sira"
    val (epk, nonce, sifreli) = sifrele(yukJson, alici, mid)
    val taslak = Zarf(P2P_SURUM, mid, tur, olusma, ilkTtl, ilkTtl, B64u.e(pk), alici.id, epk, nonce, sifreli, imza = "")
    if (sifreli.length > EN_COK_SIFRELI) throw ZarfHatasi("bicim", "sifreli govde cok buyuk")
    return taslak.copy(imza = B64u.e(imzaci.imzala(imzaMetni(taslak))))
}

/** Biçim + kimlik + imza (sözleşme §4.1). Hata: [ZarfHatasi] (`neden`: bicim | surum | imza). */
fun zarfDogrula(z: Zarf) {
    if (z.metin().toByteArray(Charsets.UTF_8).size > EN_COK_ZARF_BAYT) throw ZarfHatasi("bicim", "zarf cok buyuk")
    if (z.v != P2P_SURUM) throw ZarfHatasi("surum", "bilinmeyen surum ${z.v}")
    if (z.tur != "sos" && z.tur != "ihbar") throw ZarfHatasi("bicim", "bilinmeyen tur")
    if (!MID.matches(z.mid)) throw ZarfHatasi("bicim", "mid bicimi")
    if (z.ilkTtl !in 1..EN_COK_TTL || z.ttl !in 0..z.ilkTtl) throw ZarfHatasi("bicim", "ttl araligi")
    if (!ANAHTAR_ID.matches(z.anahtar)) throw ZarfHatasi("bicim", "anahtar kimligi")
    for (a in listOf(z.pk, z.epk, z.nonce, z.sifreli, z.imza)) if (!B64.matches(a)) throw ZarfHatasi("bicim", "base64url degil")
    if (z.sifreli.length > EN_COK_SIFRELI) throw ZarfHatasi("bicim", "sifreli govde cok buyuk")
    val pk = B64u.d(z.pk)
    val acik = P256.acik(pk)
    if (z.kid != P256.kid(pk)) throw ZarfHatasi("bicim", "mid cihaz anahtarina ait degil")
    if (B64u.d(z.nonce).size != 12) throw ZarfHatasi("bicim", "nonce 12 bayt olmali")
    P256.acik(B64u.d(z.epk))
    if (!P256.imzaDogru(acik, imzaMetni(z), z.imza)) throw ZarfHatasi("imza", "imza dogrulanamadi")
}

// ---- duyuru (sözleşme §6) -------------------------------------------------------------

data class Duyuru(
    val v: Int,
    val did: String,
    val olusma: Long,
    val son: Long,
    val anahtar: String,
    /** bati, guney, dogu, kuzey — tamsayı mikroderece; yoksa null. */
    val kutu: List<Long>?,
    val baslik: String,
    val metin: String,
    val imza: String,
) {
    fun json(): JsonObject = buildJsonObject {
        put("v", v); put("did", did); put("tur", "duyuru"); put("olusma", olusma); put("son", son); put("anahtar", anahtar)
        put("kutu", kutu?.let { JsonArray(it.map(::JsonPrimitive)) } ?: JsonNull)
        put("baslik", baslik); put("metin", metin); put("imza", imza)
    }

    companion object {
        fun oku(o: JsonObject): Duyuru {
            fun s(ad: String) = (o[ad] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw ZarfHatasi("bicim", "eksik alan: $ad")
            fun t(ad: String) = (o[ad] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull() ?: throw ZarfHatasi("bicim", "$ad tamsayi olmali")
            if ((o["tur"] as? JsonPrimitive)?.content != "duyuru") throw ZarfHatasi("bicim", "tur")
            val kutu = when (val k = o["kutu"]) {
                null, is JsonNull -> null
                is JsonArray -> k.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.content?.toLongOrNull() ?: throw ZarfHatasi("bicim", "kutu") }
                    .also { if (it.size != 4) throw ZarfHatasi("bicim", "kutu") }
                else -> throw ZarfHatasi("bicim", "kutu")
            }
            return Duyuru(t("v").toInt(), s("did"), t("olusma"), t("son"), s("anahtar"), kutu, s("baslik"), s("metin"), s("imza"))
        }
    }
}

fun duyuruImzaMetni(d: Duyuru): ByteArray = listOf(
    "QM-P2P-DUYURU-1", d.v.toString(), d.did, d.olusma.toString(), d.son.toString(), d.anahtar,
    d.kutu?.joinToString(",") ?: "-", d.baslik, d.metin,
).joinToString("\n").toByteArray(Charsets.UTF_8)

/** Yalnız gömülü (ya da güvenilen sunucudan alınmış) duyuru anahtarıyla imzalı olan doğrudur. */
fun duyuruDogru(d: Duyuru, anahtarlar: List<ProjeAnahtari>): Boolean {
    if (d.v != P2P_SURUM || d.baslik.length > 80 || d.metin.length > 500) return false
    val a = anahtarlar.firstOrNull { it.id == d.anahtar } ?: return false
    return runCatching { P256.imzaDogru(P256.acik(B64u.d(a.acik)), duyuruImzaMetni(d), d.imza) }.getOrDefault(false)
}
