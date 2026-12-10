package com.quakemind.feature.sos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Healing
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quakemind.core.data.sos.Yerler
import com.quakemind.core.designsystem.*
import com.quakemind.core.model.Ihtiyac
import com.quakemind.core.model.SecilebilirYer
import com.quakemind.core.model.SosDurumu
import com.quakemind.core.model.SosKaydi
import com.quakemind.core.model.SosKuyrukDurumu
import com.quakemind.core.model.ZamanBicimi
import java.util.Locale

/** Ekranın bütün eylemleri; route görünüm modeline bağlar. */
data class SosActions(
    val onBack: () -> Unit,
    val onRequestLocation: () -> Unit,
    val onSend: () -> Unit,
    val onStatus: (SosDurumu) -> Unit = {},
    val onPeople: (Int) -> Unit = {},
    val onNeed: (Ihtiyac) -> Unit = {},
    val onNote: (String) -> Unit = {},
    val onLoadPlaces: () -> Unit = {},
    val onPlaceQuery: (String) -> Unit = {},
    val onSelectPlace: (SecilebilirYer?) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onCancelPending: (String) -> Unit = {},
    /** A-P9: yakındaki telefonlarla taşıma anahtarı (testlerde boş). */
    val nearbyPanel: @Composable () -> Unit = {},
)

private val SosDurumu.icon: ImageVector
    get() = when (this) {
        SosDurumu.MAHSUR -> Icons.Outlined.Warning
        SosDurumu.YARALI -> Icons.Outlined.Healing
        SosDurumu.YARDIM -> Icons.Outlined.SupportAgent
    }

@Composable
fun SosScreen(
    onBack: () -> Unit,
    state: SosUiState,
    onRequestLocation: () -> Unit,
    onSend: () -> Unit,
) = SosScreen(state, SosActions(onBack, onRequestLocation, onSend))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SosScreen(state: SosUiState, actions: SosActions) {
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }
    val locationPermissions = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )
    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.any { it }) {
            permissionDenied = false
            actions.onRequestLocation()
        } else {
            permissionDenied = true
            actions.onLoadPlaces()
        }
    }
    val coordinateText = state.location?.let {
        String.format(Locale.US, "%.5f, %.5f", it.latitude, it.longitude)
    }
    val pending = state.visibleSos?.takeIf {
        it.durum == SosKuyrukDurumu.BEKLIYOR || it.durum == SosKuyrukDurumu.GONDERILIYOR
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader(title = "Acil yardım", onBack = actions.onBack, subtitle = "Hayati tehlikede önce 112’yi ara.")

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "sos_emergency_call", contentType = "sos_emergency_call") {
                QuakeCard {
                    Text("Hayati tehlikede 112'yi arayın", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Spacer(Modifier.height(6.dp))
                    Text("Uygulama üzerinden SOS göndermek acil çağrı merkezini aramanın yerini tutmaz.", fontSize = 14.sp, color = Zinc600)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
                            try { context.startActivity(dial) } catch (_: Exception) {}
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AfetCrimson, contentColor = MaterialTheme.colorScheme.onError),
                    ) {
                        Icon(Icons.Outlined.Call, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("112 Acil Çağrı Merkezi'ni Ara", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // J-202: düdük (web'de J-50). İnternet gerekmez, SOS gönderilmeden de çalar.
            item(key = "sos_whistle", contentType = "sos_whistle") {
                WhistleCard()
            }

            state.visibleSos?.let { sos ->
                item(key = "sos_last", contentType = "sos_last") {
                    LastSosCard(
                        sos, onRetry = actions.onRetry, onCancel = { actions.onCancelPending(sos.yerelId) },
                        p2pIletilen = state.p2pIletilen, p2pAnahtarYok = state.p2pAnahtarYok, nearbyPanel = actions.nearbyPanel,
                    )
                }
            }

            item(key = "sos_status", contentType = "sos_status") {
                QuakeCard {
                    Text("1. Durumun ne?", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Text(
                        "Seçmezsen çağrı en yüksek öncelikle gider; ekip durumu seçmediğini görür.",
                        fontSize = 12.sp, color = Zinc600,
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SosDurumu.entries.forEach { option ->
                            StatusOption(option, selected = state.status == option, onClick = { actions.onStatus(option) })
                        }
                    }
                }
            }

            item(key = "sos_location", contentType = "sos_location") {
                QuakeCard {
                    Text("2. Konumun", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Text("Konum yalnız SOS gönderdiğinde sunucuya iletilir.", fontSize = 12.sp, color = Zinc600)
                    Spacer(Modifier.height(10.dp))
                    when {
                        coordinateText != null -> {
                            Text("GPS konumu: $coordinateText", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc900)
                            Text(
                                "Ölçülen doğruluk: ${state.accuracyMeters?.let { "yaklaşık ${it.toInt()} metre" } ?: "bilinmiyor"}",
                                fontSize = 12.sp, color = Zinc600,
                            )
                        }
                        state.selectedPlace != null -> SelectedPlace(state.selectedPlace, onClear = { actions.onSelectPlace(null) })
                        else -> Text("Konum henüz alınmadı.", fontSize = 14.sp, color = Zinc600)
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            val allowed = locationPermissions.any {
                                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                            }
                            if (allowed) actions.onRequestLocation()
                            else requestPermission.launch(locationPermissions)
                        },
                        enabled = !state.isLocating && !state.isSending,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.LocationOn, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isLocating) "Konum alınıyor..." else "Güncel GPS Konumunu Al")
                    }
                    if (permissionDenied) {
                        Text("Konum izni verilmedi. Mahalleni seçerek de SOS gönderebilirsin.", fontSize = 12.sp, color = AfetCrimson)
                    }
                    if (state.location == null && state.selectedPlace == null) {
                        Spacer(Modifier.height(8.dp))
                        PlacePicker(state, actions)
                    }
                }
            }

            item(key = "sos_details", contentType = "sos_details") {
                QuakeCard {
                    Text("3. Ayrıntılar (isteğe bağlı)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kaç kişisiniz?", fontSize = 14.sp, color = Zinc900, modifier = Modifier.weight(1f))
                        IconButton(onClick = { actions.onPeople(-1) }, enabled = state.peopleCount > 1) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Bir kişi azalt")
                        }
                        Text(
                            "${state.peopleCount}",
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950,
                            modifier = Modifier.semantics { contentDescription = "${state.peopleCount} kişi" },
                        )
                        IconButton(onClick = { actions.onPeople(1) }, enabled = state.peopleCount < 500) {
                            Icon(Icons.Outlined.Add, contentDescription = "Bir kişi artır")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Neye ihtiyacınız var?", fontSize = 14.sp, color = Zinc900)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Ihtiyac.entries.forEach { need ->
                            FilterChip(
                                selected = need in state.needs,
                                onClick = { actions.onNeed(need) },
                                label = { Text(need.ad) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.note,
                        onValueChange = actions.onNote,
                        label = { Text("Not (ör. 3. kat, merdiven çöktü)") },
                        supportingText = { Text("${state.note.length}/500") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                    )
                }
            }

            item(key = "sos_submit", contentType = "sos_submit") {
                QuakeCard {
                    Button(
                        onClick = actions.onSend,
                        enabled = state.hasLocation && !state.isLocating && !state.isSending && pending == null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AfetCrimson, contentColor = MaterialTheme.colorScheme.onError),
                    ) {
                        Text(
                            when {
                                state.isSending -> "Gönderiliyor..."
                                state.isLocating -> "Konum alınıyor..."
                                state.visibleSos?.durum == SosKuyrukDurumu.GONDERILDI -> "SOS'u Güncelle"
                                else -> "SOS Gönder"
                            },
                            fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            pending != null -> "Bekleyen SOS'un var; o gönderilince ya da vazgeçince yeniden basabilirsin."
                            !state.hasLocation -> "Göndermek için önce konum al ya da mahalleni seç."
                            else -> "Bağlantı yoksa SOS bu telefonda saklanır ve bağlantı gelince kendiliğinden gider."
                        },
                        fontSize = 12.sp, color = Zinc600,
                    )
                    if (state.error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(state.error, fontSize = 14.sp, color = AfetCrimson)
                    }
                }
            }

            item(key = "sos_sms", contentType = "sos_sms") {
                QuakeCard {
                    Text("SMS ile alternatif iletişim", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Text("Mesaj, SMS uygulamasında alıcı seçip gönderince iletilir.", fontSize = 12.sp, color = Zinc600)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            val freshLocation = state.location.takeIf {
                                val measuredAt = state.locationTimeMillis
                                measuredAt != null && System.currentTimeMillis() - measuredAt <= 120_000
                            }
                            val locationSuffix = freshLocation?.let {
                                " Konumum: https://maps.google.com/?q=${it.latitude},${it.longitude}"
                            } ?: state.selectedPlace?.let { " Bulunduğum yer: ${it.ad}, ${it.bolgeAd}." }
                                ?: " Konumum alınamadı."
                            val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                                putExtra("sms_body", "ACİL DURUM! Yardıma ihtiyacım var.$locationSuffix")
                            }
                            try { context.startActivity(sms) } catch (_: Exception) {}
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Sms, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Acil SMS Taslağı Hazırla")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusOption(option: SosDurumu, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) AfetCrimsonMuted else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) AfetCrimson else Zinc200),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(option.icon, contentDescription = null, tint = if (selected) AfetCrimson else Zinc600, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(option.etiket, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                Text(option.aciklama, fontSize = 12.sp, color = Zinc600)
            }
        }
    }
}

@Composable
private fun SelectedPlace(place: SecilebilirYer, onClear: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Seçilen yer: ${place.ad}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc900)
            Text(
                "${place.bolgeAd} · Ekip yerin merkezine yönlendirilir; GPS alabilirsen daha doğru olur.",
                fontSize = 12.sp, color = Zinc600,
            )
        }
        IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, contentDescription = "Seçimi kaldır") }
    }
}

@Composable
private fun PlacePicker(state: SosUiState, actions: SosActions) {
    val places = state.places
    if (places == null) {
        TextButton(onClick = actions.onLoadPlaces, enabled = !state.placesLoading) {
            Text(if (state.placesLoading) "Liste yükleniyor..." else "GPS yok mu? Mahalleni seç")
        }
        return
    }
    if (places.kaynak == Yerler.Kaynak.YOK) {
        Text(
            "Mahalle listesi alınamadı ve telefonda kopyası yok. Bağlantı gelince yeniden dene ya da SMS gönder.",
            fontSize = 12.sp, color = Zinc600,
        )
        TextButton(onClick = actions.onLoadPlaces, enabled = !state.placesLoading) { Text("Yeniden dene") }
        return
    }
    OutlinedTextField(
        value = state.placeQuery,
        onValueChange = actions.onPlaceQuery,
        label = { Text("Mahalle, köy ya da ilçe ara") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Liste yalnız harita altlığı üretilmiş bölgeleri kapsar (${places.liste.size} yer" +
            (if (places.kaynak == Yerler.Kaynak.TELEFON) ", telefondaki kopya)." else ")."),
        fontSize = 12.sp, color = Zinc600,
    )
    val results = state.placeResults
    if (state.placeQuery.isNotBlank()) {
        if (results.isEmpty()) {
            Text("“${state.placeQuery}” ile başlayan yer yok.", fontSize = 13.sp, color = Zinc600)
        } else {
            Column {
                results.forEachIndexed { index, place ->
                    if (index > 0) HorizontalDivider(color = Zinc200)
                    TextButton(onClick = { actions.onSelectPlace(place) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(place.ad, fontSize = 14.sp, color = Zinc950)
                            Text(place.bolgeAd, fontSize = 12.sp, color = Zinc600)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LastSosCard(
    sos: SosKaydi,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    p2pIletilen: Int? = null,
    p2pAnahtarYok: Boolean = false,
    nearbyPanel: @Composable () -> Unit = {},
) {
    val pressedAt = ZamanBicimi.goster(sos.olusturma)
    QuakeCard {
        when (sos.durum) {
            SosKuyrukDurumu.GONDERILDI -> {
                Text("SOS sunucuya kaydedildi", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AfetGreen)
                Text("Kayıt numarası: ${sos.sunucuId.orEmpty()} · Basıldı: $pressedAt", fontSize = 13.sp, color = Zinc700)
                if (sos.guncellendi) {
                    Text("Açık çağrın vardı; yeni kayıt açılmadı, o çağrı güncellendi.", fontSize = 12.sp, color = Zinc600)
                }
                Text("Bir kurtarma ekibinin görevlendirildiği henüz doğrulanmadı.", fontSize = 12.sp, color = Zinc600)
            }
            SosKuyrukDurumu.BEKLIYOR, SosKuyrukDurumu.GONDERILIYOR -> {
                Text("SOS bu telefonda kaydedildi, sunucuya henüz ulaşmadı", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AfetBlue)
                Text(
                    "Bağlantı gelince kendiliğinden gönderilecek; aynı SOS iki kez kaydedilmez. Basıldı: $pressedAt",
                    fontSize = 13.sp, color = Zinc700,
                )
                sos.hata?.let { Text(it, fontSize = 12.sp, color = Zinc600) }
                Text("Beklerken 112'yi aramayı ya da SMS göndermeyi deneyin.", fontSize = 12.sp, color = Zinc600)
                // A-P11: telefona iletilmek merkeze ulaşmak değildir; "ulaştı" yalnız sunucu kabul edince.
                when {
                    p2pIletilen != null && p2pIletilen > 0 -> Text(
                        "SOS'un yakındaki $p2pIletilen telefona iletildi; henüz merkeze ulaşmadı.",
                        fontSize = 12.sp, color = Zinc700,
                    )
                    p2pIletilen != null -> Text(
                        "SOS yakındaki telefonlara verilmek üzere hazır; henüz hiçbir telefona iletilmedi.",
                        fontSize = 12.sp, color = Zinc600,
                    )
                    p2pAnahtarYok -> Text(
                        "Telefondan telefona taşıma için bu telefonun bir kez sunucuya bağlanmış olması gerekir.",
                        fontSize = 12.sp, color = Zinc600,
                    )
                }
                nearbyPanel()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onRetry, enabled = sos.durum == SosKuyrukDurumu.BEKLIYOR) { Text("Şimdi dene") }
                    TextButton(onClick = onCancel, enabled = sos.durum == SosKuyrukDurumu.BEKLIYOR) { Text("Vazgeç") }
                }
            }
            SosKuyrukDurumu.REDDEDILDI -> {
                Text("Sunucu SOS'u kabul etmedi", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AfetCrimson)
                Text(sos.hata ?: "Neden bildirilmedi.", fontSize = 13.sp, color = Zinc700)
                Text("112'yi arayın ya da bilgileri düzeltip yeniden gönderin. Basıldı: $pressedAt", fontSize = 12.sp, color = Zinc600)
            }
            SosKuyrukDurumu.SURESI_DOLDU -> {
                Text("SOS 72 saatte gönderilemedi", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                Text(
                    "Eski konumla ekip yanlış yere gitmesin diye artık gönderilmeyecek. Hâlâ yardım gerekiyorsa yeniden basın. Basıldı: $pressedAt",
                    fontSize = 13.sp, color = Zinc700,
                )
            }
        }
    }
}

/** Düdük kartı (J-202): enkaz altındaki kişinin telefonu üç kısa ses çalar, ekip sesi duyar. */
@Composable
private fun WhistleCard() {
    val context = LocalContext.current
    val playing by com.quakemind.feature.duduk.DudukServisi.caliyor.collectAsStateWithLifecycle()
    // Bildirimdeki "Durdur" için bildirim izni; verilmese de düdük çalar (uygulamadan durdurulur).
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        com.quakemind.feature.duduk.DudukServisi.baslat(context)
    }
    QuakeCard {
        Text("Düdük", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
        Spacer(Modifier.height(6.dp))
        Text(
            "Enkaz altındaysan telefon üç kısa ses çalar; ekip sesi duyup yerini bulur. " +
                "İnternet gerekmez, ekran kapansa da çalar.",
            fontSize = 14.sp, color = Zinc600,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                if (playing) com.quakemind.feature.duduk.DudukServisi.durdur(context)
                else if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else com.quakemind.feature.duduk.DudukServisi.baslat(context)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            border = BorderStroke(if (playing) 2.dp else 1.dp, if (playing) AfetCrimson else Zinc300),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (playing) AfetCrimson.copy(alpha = 0.12f) else Color.Transparent,
                contentColor = Zinc950,
            ),
        ) {
            Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (playing) "Düdüğü durdur" else "Düdük sesi çal", fontWeight = FontWeight.SemiBold)
        }
    }
}
