package com.quakemind.feature.server

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quakemind.core.designsystem.*
import com.quakemind.core.network.sunucu.SunucuProfili

data class ServerActions(
    val onBack: () -> Unit,
    val onStartScan: () -> Unit,
    val onStopScan: () -> Unit,
    val onQr: (String) -> Unit,
    val onPaste: (String) -> Unit,
    val onSelect: (SunucuProfili) -> Unit,
    val onSelectAnyway: () -> Unit,
    val onRemove: (SunucuProfili) -> Unit,
)

@Composable
fun ServerScreen(state: ServerUiState, actions: ServerActions) {
    val context = LocalContext.current
    var cameraDenied by remember { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraDenied = !granted
        if (granted) actions.onStartScan()
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader("Sunucu", subtitle = "Uygulamanın bağlandığı yer", onBack = actions.onBack)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "purpose") {
                Text(
                    "İnternet yokken laptop sunucu olur. Laptopun Wi-Fi'ına bağlanıp konsoldaki " +
                        "Profil › Telefon bağlantısı QR'ini okutun; SOS ve ihbarlar laptopa gider.",
                    fontSize = 14.sp, color = Zinc600,
                )
            }
            item(key = "active") { ActiveCard(state.active) }
            item(key = "add") {
                QuakeCard {
                    Text("Yerel sunucu ekle", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                    Spacer(Modifier.height(8.dp))
                    if (state.scanning) {
                        QrTarayici(
                            onFound = actions.onQr,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
                        )
                        TextButton(onClick = actions.onStopScan) { Text("Taramayı kapat") }
                    } else {
                        Button(
                            onClick = {
                                val granted = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                if (granted) actions.onStartScan() else askCamera.launch(Manifest.permission.CAMERA)
                            },
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("QR okut")
                        }
                    }
                    if (cameraDenied) {
                        Text("Kamera izni verilmedi; QR metnini aşağıya yapıştırabilirsiniz.", fontSize = 12.sp, color = AfetCrimson)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.pasteText,
                        onValueChange = actions.onPaste,
                        label = { Text("ya da QR metnini yapıştırın") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                    OutlinedButton(
                        onClick = { actions.onQr(state.pasteText) },
                        enabled = state.pasteText.isNotBlank() && !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Metni kullan") }
                    if (state.busy) Text("Sunucu yoklanıyor...", fontSize = 13.sp, color = Zinc600)
                    state.message?.let { Text(it, fontSize = 13.sp, color = AfetGreen) }
                    state.error?.let { Text(it, fontSize = 13.sp, color = AfetCrimson) }
                    state.unreachable?.let {
                        TextButton(onClick = actions.onSelectAnyway) { Text("Yine de bu sunucuyu seç") }
                    }
                }
            }
            item(key = "list_title") {
                Text("Bilinen sunucular", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
            }
            items(state.servers, key = { it.id }) { server ->
                ServerRow(server, active = server.id == state.active?.id, actions)
            }
            item(key = "security") {
                Text(
                    "Yerel sunucuya yalnız QR'deki adreslerde ve QR'deki sertifika parmak izi tutarsa bağlanılır; " +
                        "parmak izinin ilk hanelerini konsoldakiyle karşılaştırın. Canlı sunucunun oturumu yerel " +
                        "sunucuya gönderilmez; her sunucuda ayrı giriş yapılır.",
                    fontSize = 12.sp, color = Zinc600,
                )
            }
        }
    }
}

@Composable
private fun ActiveCard(active: SunucuProfili?) {
    QuakeCard {
        Text("Şu an bağlı", fontSize = 12.sp, color = Zinc600)
        Text(active?.ad ?: "—", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
        active?.let {
            Text(it.tabanUrl, fontSize = 13.sp, color = Zinc700, fontFamily = FontFamily.Monospace)
            it.kisaParmakIzi?.let { fp ->
                Text("Sertifika parmak izi: $fp…", fontSize = 13.sp, color = Zinc700, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun ServerRow(server: SunucuProfili, active: Boolean, actions: ServerActions) {
    QuakeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(server.ad + if (active) " (seçili)" else "", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Zinc950)
                Text(
                    server.adresler.joinToString("  "),
                    fontSize = 12.sp, color = Zinc600, fontFamily = FontFamily.Monospace,
                )
                server.kisaParmakIzi?.let { Text("Parmak izi: $it…", fontSize = 12.sp, color = Zinc600, fontFamily = FontFamily.Monospace) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { actions.onSelect(server) }) { Text(if (active) "Bağlantıyı sına" else "Seç") }
            if (server.yerel) TextButton(onClick = { actions.onRemove(server) }) { Text("Kaldır") }
        }
    }
}
