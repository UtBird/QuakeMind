package com.quakemind.feature.report

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Domain
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Traffic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quakemind.core.designsystem.*
import com.quakemind.core.model.IncidentType
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.Urgency
import com.quakemind.core.model.NlpAnalysis
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.LaunchedEffect
import com.quakemind.feature.location.DeviceLocationFix

private data class ReportCategory(
    val type: IncidentType,
    val label: String,
    val icon: ImageVector,
)

private val REPORT_CATEGORIES = listOf(
    ReportCategory(IncidentType.DEBRIS, "Enkaz / Mahsur", Icons.Outlined.Report),
    ReportCategory(IncidentType.BUILDING_DAMAGE, "Ağır Bina Hasarı", Icons.Outlined.Domain),
    ReportCategory(IncidentType.FIRE, "Yangın / Gaz Kaçağı", Icons.Outlined.LocalFireDepartment),
    ReportCategory(IncidentType.ROAD_CLOSURE, "Yol Kapanması", Icons.Outlined.Traffic),
    ReportCategory(IncidentType.MEDICAL, "Acil Tıbbi İhtiyaç", Icons.Outlined.MedicalServices),
)

private val URGENCY_OPTIONS = listOf(
    Pair(Urgency.LOW, "Düşük"),
    Pair(Urgency.MEDIUM, "Orta"),
    Pair(Urgency.HIGH, "Yüksek"),
    Pair(Urgency.CRITICAL, "Kritik"),
)

@Composable
fun ReportScreen(
    trackingCode: String?,
    onSubmit: (description: String, type: IncidentType, urgency: Urgency, peopleCount: Int, injuredCount: Int, location: GeoPoint, deviceFix: DeviceLocationFix?) -> Unit,
    onBack: () -> Unit,
    isSubmitting: Boolean = false,
    submissionError: String? = null,
    syncWarning: String? = null,
    locationFix: DeviceLocationFix? = null,
    isLocating: Boolean = false,
    locationError: String? = null,
    onRequestLocation: () -> Unit = {},
    analysis: NlpAnalysis? = null,
    analysisFresh: Boolean = false,
    isAnalyzing: Boolean = false,
    analysisError: String? = null,
    onAnalyze: (String) -> Unit = {},
    onDescriptionChange: (String) -> Unit = {},
    /** "Metindeki adres" ile gönderim (G-02): konumu sunucu incelemeden alır. */
    onSubmitTextLocation: ((description: String, type: IncidentType, urgency: Urgency, peopleCount: Int, injuredCount: Int) -> Unit)? = null,
    /** İhtiyaç talebi (G-12). */
    onSubmitNeed: ((needs: List<String>, peopleCount: Int, note: String, location: GeoPoint, deviceFix: DeviceLocationFix?) -> Unit)? = null,
    onPhoto: (() -> Unit)? = null,
    successNote: String? = null,
) {
    var mode by rememberSaveable { mutableStateOf("metin") }
    var selectedNeeds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var needPeople by rememberSaveable { mutableIntStateOf(1) }
    var needNote by rememberSaveable { mutableStateOf("") }
    var useTextLocation by rememberSaveable { mutableStateOf(false) }
    var selectedType by rememberSaveable { mutableStateOf(IncidentType.DEBRIS) }
    var selectedUrgency by rememberSaveable { mutableStateOf(Urgency.CRITICAL) }
    var description by rememberSaveable { mutableStateOf("") }
    var peopleCount by rememberSaveable { mutableIntStateOf(0) }
    var injuredCount by rememberSaveable { mutableIntStateOf(0) }
    var latitude by rememberSaveable { mutableStateOf("") }
    var longitude by rememberSaveable { mutableStateOf("") }
    var manualLocation by rememberSaveable { mutableStateOf(false) }
    val selectedFix = locationFix.takeUnless { manualLocation }
    val manualPoint = remember(latitude, longitude) {
        val lat = latitude.trim().replace(',', '.').toDoubleOrNull()
        val lon = longitude.trim().replace(',', '.').toDoubleOrNull()
        if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
            GeoPoint(lat, lon)
        } else null
    }

    val location = if (manualLocation) manualPoint else selectedFix?.point
    val textLocationAvailable = mode == "metin" && analysisFresh && analysis?.locationResolved == true
    val usingTextLocation = useTextLocation && textLocationAvailable

    // Modelin önerisi forma yazılır; kullanıcı değiştirebilir (G-02). Tanınmayan kategori seçimi bozmaz.
    LaunchedEffect(analysis?.analysisId) {
        val result = analysis ?: return@LaunchedEffect
        REPORT_CATEGORIES.firstOrNull { it.type == result.category }?.let { selectedType = it.type }
        if (result.urgencyKnown) selectedUrgency = result.urgency
        result.peopleMentioned.firstOrNull()?.let { if (peopleCount == 0) peopleCount = it.coerceIn(0, 500) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Top App Bar
        ScreenHeader(title = "İhbar oluştur", onBack = onBack, subtitle = "Bağlantı kesilse de ihbarın cihazına kaydedilir.")

        if (trackingCode != null) {
            // Success Screen
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = CircleShape,
                    color = AfetGreenMuted,
                    border = BorderAfetGreenBorder,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = AfetGreen, modifier = Modifier.size(32.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("İhbarınız Başarıyla Kaydedildi", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                Spacer(Modifier.height(6.dp))
                Text(
                    successNote ?: "İhbarınız cihazınıza kaydedildi. Sunucuya ulaştığı henüz doğrulanmadı.",
                    fontSize = 14.sp,
                    color = Zinc500,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                QuakeCard {
                    Text("Takip Kodu", fontSize = 12.sp, color = Zinc400, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = trackingCode,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AfetCrimson,
                        letterSpacing = 2.sp,
                    )
                }
                if (syncWarning != null) {
                    Text(syncWarning, color = AfetCrimson, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = Shape8dp,
                    colors = ButtonDefaults.buttonColors(containerColor = AfetCrimson, contentColor = MaterialTheme.colorScheme.onError),
                ) {
                    Text("Ana Sayfaya Dön", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            // Form Screen
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "report_mode", contentType = "mode") {
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOfNotNull(
                            "metin" to "Yazılı ihbar",
                            "ihtiyac" to "İhtiyaç talebi",
                            if (onPhoto != null) "fotograf" to "Fotoğraf" else null,
                        ).forEach { (key, label) ->
                            val selected = mode == key
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .selectable(selected = selected, role = Role.Tab, onClick = {
                                        if (key == "fotograf") onPhoto?.invoke() else mode = key
                                    }),
                                shape = Shape6dp,
                                color = if (selected) AfetBlue else Zinc50,
                                border = BorderZinc200,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else Zinc700,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (mode == "ihtiyac") "Su, gıda, barınma gibi ihtiyacını ve kaç kişi olduğunuzu bildir; dağıtımı koordinatörler planlar."
                        else "Gördüğün hasarı ya da durumu yaz. Bağlantı varsa metin modelde incelenir, koordinatör sonucu görür.",
                        fontSize = 12.sp, color = Zinc600,
                    )
                }

                item(key = "report_gps_chip", contentType = "gps_chip") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = Shape8dp,
                        color = Zinc50,
                        border = BorderZinc200,
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("İhbar Konumu", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                            if (!manualLocation) {
                                val message = when {
                                    isLocating -> "Cihaz konumu alınıyor…"
                                    selectedFix != null -> selectedFix.accuracyMetres?.let {
                                        "Cihaz konumu hazır · ±${it.toInt()} m"
                                    } ?: "Cihaz konumu hazır"
                                    else -> locationError ?: "Cihaz konumu bekleniyor."
                                }
                                Text(message, fontSize = 12.sp, color = Zinc600)
                                if (!isLocating) {
                                    TextButton(onClick = onRequestLocation) {
                                        Text(if (selectedFix != null) "Konumu güncelle" else "Cihaz konumunu al")
                                    }
                                }
                                TextButton(onClick = { manualLocation = true }) { Text("Koordinatları elle gir") }
                                if (textLocationAvailable) {
                                    TextButton(onClick = { useTextLocation = !useTextLocation }) {
                                        Text(
                                            if (usingTextLocation) "Cihaz konumunu kullan"
                                            else "Metindeki adresi kullan: ${analysis?.locationText ?: "çözülen adres"}",
                                        )
                                    }
                                    if (usingTextLocation) {
                                        Text("İhbar metindeki adrese düşecek; koordinatı sunucu incelemeden alır.", fontSize = 12.sp, color = Zinc600)
                                    }
                                }
                            } else {
                                val coordinatesKeyboard = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    autoCorrectEnabled = false,
                                )
                                OutlinedTextField(
                                    value = latitude,
                                    onValueChange = { latitude = it },
                                    label = { Text("Enlem (ör. 39.92)") },
                                    singleLine = true,
                                    keyboardOptions = coordinatesKeyboard,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = longitude,
                                    onValueChange = { longitude = it },
                                    label = { Text("Boylam (ör. 32.85)") },
                                    singleLine = true,
                                    keyboardOptions = coordinatesKeyboard,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    if (manualPoint != null) "Girilen koordinatların gerçek konumu gösterdiğini kontrol edin."
                                    else "Enlem -90 ile 90, boylam -180 ile 180 arasında olmalı.",
                                    fontSize = 12.sp,
                                    color = Zinc600,
                                )
                                TextButton(onClick = {
                                    manualLocation = false
                                    if (locationFix == null && !isLocating) onRequestLocation()
                                }) { Text("Cihaz konumunu kullan") }
                            }
                        }
                    }
                }

                if (mode == "ihtiyac") {
                    item(key = "need_choices", contentType = "needs") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Neye ihtiyacınız var? (birden çok seçebilirsin)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Zinc950)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                NEED_OPTIONS.forEach { (key, label) ->
                                    val on = key in selectedNeeds
                                    FilterChip(
                                        selected = on,
                                        onClick = { selectedNeeds = if (on) selectedNeeds - key else selectedNeeds + key },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Kaç kişisiniz?", fontSize = 14.sp, color = Zinc700, modifier = Modifier.weight(1f))
                                IconButton(onClick = { if (needPeople > 1) needPeople -= 1 }, modifier = Modifier.size(32.dp).background(Zinc100, CircleShape)) {
                                    Icon(Icons.Outlined.Remove, contentDescription = "Bir kişi azalt", modifier = Modifier.size(14.dp))
                                }
                                Text("$needPeople", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Zinc950)
                                IconButton(onClick = { if (needPeople < 500) needPeople += 1 }, modifier = Modifier.size(32.dp).background(Zinc100, CircleShape)) {
                                    Icon(Icons.Outlined.Add, contentDescription = "Bir kişi artır", modifier = Modifier.size(14.dp))
                                }
                            }
                            OutlinedTextField(
                                value = needNote,
                                onValueChange = { if (it.length <= 1000) needNote = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Not (isteğe bağlı)") },
                                placeholder = { Text("ör. bebek maması, 2 yaşlı", fontSize = 14.sp, color = Zinc400) },
                                maxLines = 4,
                                shape = Shape8dp,
                            )
                            Button(
                                onClick = { location?.let { onSubmitNeed?.invoke(selectedNeeds, needPeople, needNote, it, selectedFix) } },
                                enabled = !isSubmitting && selectedNeeds.isNotEmpty() && location != null && onSubmitNeed != null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).navigationBarsPadding(),
                                shape = Shape8dp,
                                colors = ButtonDefaults.buttonColors(containerColor = AfetCrimson, contentColor = MaterialTheme.colorScheme.onError),
                            ) {
                                Text(if (isSubmitting) "Cihaza kaydediliyor..." else "İhtiyaç Talebini Gönder", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (submissionError != null) Text(submissionError, color = AfetCrimson, fontSize = 12.sp)
                        }
                    }
                }

                if (mode == "metin") {
                // 2. Category Header
                item(key = "report_category_header", contentType = "section_header") {
                    Text("İhbar Kategorisi", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Zinc950)
                }

                // 2. Category Items (Recycled)
                items(
                    items = REPORT_CATEGORIES,
                    key = { it.type.name },
                    contentType = { "report_category_tile" },
                ) { cat ->
                    val selected = selectedType == cat.type
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedType = cat.type },
                        shape = Shape8dp,
                        color = if (selected) AfetCrimsonMuted else MaterialTheme.colorScheme.surface,
                        border = if (selected) BorderAfetCrimsonBorder else BorderZinc200,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                cat.icon,
                                contentDescription = null,
                                tint = if (selected) AfetCrimson else Zinc600,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = cat.label,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) AfetCrimson else Zinc900,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Box(Modifier.size(6.dp).background(AfetCrimson, CircleShape))
                            }
                        }
                    }
                }

                // 3. Urgency Level
                item(key = "report_urgency_selector", contentType = "urgency_selector") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Aciliyet Seviyesi", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Zinc950)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            maxItemsInEachRow = 2,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            URGENCY_OPTIONS.forEach { (urg, label) ->
                                val selected = selectedUrgency == urg
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .selectable(selected = selected, role = Role.RadioButton, onClick = { selectedUrgency = urg }),
                                    shape = Shape6dp,
                                    color = if (selected) AfetCrimson else Zinc50,
                                    border = if (selected) BorderAfetCrimsonBorder else BorderZinc200,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            fontSize = 14.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.onError else Zinc700,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Steppers: People and Injured
                item(key = "report_steppers", contentType = "steppers") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // People Count
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = Shape8dp,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderZinc200,
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Mahsur Kişi", fontSize = 12.sp, color = Zinc500, fontWeight = FontWeight.Medium)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = { if (peopleCount > 0) peopleCount -= 1 },
                                        modifier = Modifier.size(28.dp).background(Zinc100, CircleShape),
                                    ) {
                                        Icon(Icons.Outlined.Remove, contentDescription = null, modifier = Modifier.size(14.dp))
                                    }
                                    Text("$peopleCount", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Zinc950)
                                    IconButton(
                                        onClick = { if (peopleCount < 500) peopleCount += 1 },
                                        modifier = Modifier.size(28.dp).background(Zinc100, CircleShape),
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }

                        // Injured Count
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = Shape8dp,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderZinc200,
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Yaralı Sayısı", fontSize = 12.sp, color = Zinc500, fontWeight = FontWeight.Medium)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = { if (injuredCount > 0) injuredCount -= 1 },
                                        modifier = Modifier.size(28.dp).background(Zinc100, CircleShape),
                                    ) {
                                        Icon(Icons.Outlined.Remove, contentDescription = null, modifier = Modifier.size(14.dp))
                                    }
                                    Text("$injuredCount", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = AfetCrimson)
                                    IconButton(
                                        onClick = { if (injuredCount < 500) injuredCount += 1 },
                                        modifier = Modifier.size(28.dp).background(Zinc100, CircleShape),
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Description TextField
                item(key = "report_description", contentType = "description_field") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = description,
                            onValueChange = {
                                if (it.length <= 1000) {
                                    description = it
                                    onDescriptionChange(it)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                            label = { Text("Durum açıklaması") },
                            minLines = 3,
                            maxLines = 6,
                            placeholder = { Text("Bina katı, adres detayı veya yardım ihtiyacını yazın...", fontSize = 14.sp, color = Zinc400) },
                            shape = Shape8dp,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AfetCrimson,
                                unfocusedBorderColor = Zinc200,
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            ),
                        )
                    }
                }

                item(key = "report_analysis", contentType = "analysis") {
                    AnalysisCard(
                        analysis = analysis,
                        fresh = analysisFresh,
                        isAnalyzing = isAnalyzing,
                        error = analysisError,
                        canAnalyze = description.trim().length >= 5,
                        onAnalyze = { onAnalyze(description) },
                    )
                }

                // 6. Submit Button
                item(key = "report_submit_button", contentType = "cta") {
                    Button(
                        onClick = {
                            if (usingTextLocation) {
                                onSubmitTextLocation?.invoke(description, selectedType, selectedUrgency, peopleCount, injuredCount)
                            } else {
                                location?.let { onSubmit(description, selectedType, selectedUrgency, peopleCount, injuredCount, it, selectedFix) }
                            }
                        },
                        enabled = !isSubmitting && description.isNotBlank() && (location != null || usingTextLocation),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .navigationBarsPadding(),
                        shape = Shape8dp,
                        colors = ButtonDefaults.buttonColors(containerColor = AfetCrimson, contentColor = MaterialTheme.colorScheme.onError),
                    ) {
                        Text(if (isSubmitting) "Cihaza kaydediliyor..." else "İhbarı Kaydet ve Gönderime Al", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (submissionError != null) {
                        Text(submissionError, color = AfetCrimson, fontSize = 12.sp)
                    }
                }
                }
            }
        }
    }
}

private val NEED_OPTIONS = listOf(
    "su" to "Su",
    "gida" to "Gıda",
    "barinma" to "Barınma",
    "isinma" to "Isınma",
    "ilac" to "İlaç, ilk yardım",
    "tuvalet" to "Tuvalet, hijyen",
)

private val NEED_NAMES = NEED_OPTIONS.toMap()

@Composable
private fun AnalysisCard(
    analysis: NlpAnalysis?,
    fresh: Boolean,
    isAnalyzing: Boolean,
    error: String?,
    canAnalyze: Boolean,
    onAnalyze: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = Shape8dp, color = Zinc50, border = BorderZinc200) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Metin incelemesi", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
            when {
                isAnalyzing -> Text("Metin modelde inceleniyor…", fontSize = 12.sp, color = Zinc600)
                analysis != null && fresh -> {
                    val label = if (analysis.irrelevant) "Model metni afetle ilgisiz buldu" else analysis.categoryLabel ?: "Kategori belirsiz"
                    Text("Model: $label", fontSize = 13.sp, color = Zinc900, fontWeight = FontWeight.Medium)
                    if (analysis.urgencyKnown && !analysis.irrelevant) {
                        Text("Önerilen aciliyet: ${URGENCY_OPTIONS.first { it.first == analysis.urgency }.second}", fontSize = 12.sp, color = Zinc700)
                    }
                    analysis.locationText?.let {
                        Text("Metindeki yer: $it" + if (analysis.locationResolved) "" else " (haritada bulunamadı)", fontSize = 12.sp, color = Zinc700)
                    }
                    if (analysis.needs.isNotEmpty()) {
                        Text("İhtiyaçlar: " + analysis.needs.joinToString(", ") { NEED_NAMES[it] ?: it }, fontSize = 12.sp, color = Zinc700)
                    }
                    if (analysis.peopleMentioned.isNotEmpty()) {
                        Text("Geçen kişi sayısı: " + analysis.peopleMentioned.joinToString(", "), fontSize = 12.sp, color = Zinc700)
                    }
                    Text(
                        "Kategori ve aciliyet forma öneri olarak yazıldı; değiştirebilirsin. İnceleme ihbarla birlikte gider.",
                        fontSize = 12.sp, color = Zinc600,
                    )
                }
                analysis != null -> Text("Metin incelemeden sonra değişti; göndermeden önce yeniden inceletin ya da incelemesiz gönderin.", fontSize = 12.sp, color = Zinc600)
                else -> Text("İsteğe bağlı. Göndermeden incelemezsen gönderirken bir kez denenir; bağlantı yoksa ihbar incelemesiz gider.", fontSize = 12.sp, color = Zinc600)
            }
            error?.let { Text(it, fontSize = 12.sp, color = AfetCrimson) }
            TextButton(onClick = onAnalyze, enabled = canAnalyze && !isAnalyzing) {
                Text(if (analysis != null) "Yeniden incelet" else "Metni incelet")
            }
        }
    }
}
