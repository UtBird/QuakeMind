package com.quakemind.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.quakemind.core.designsystem.*
import com.quakemind.core.ui.state.AppUiState

@Composable
fun ProfileScreen(state: AppUiState, onOperations: () -> Unit, onBack: (() -> Unit)? = null) {
    ProfileScreen(ProfileUiState(session = state.session), onOperations, onBack)
}

@Composable
fun ProfileScreen(
    state: ProfileUiState,
    onOperations: () -> Unit,
    onBack: (() -> Unit)? = null,
    darkTheme: Boolean = false,
    onDarkThemeChange: ((Boolean) -> Unit)? = null,
    onChangePassword: (() -> Unit)? = null,
    onServer: (() -> Unit)? = null,
    onProvincePackage: (() -> Unit)? = null,
    onLogout: (() -> Unit)? = null,
    serverName: String = "",
) {
    val session = state.session
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader("Profil", subtitle = "Hesabın ve erişimlerin", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "account", contentType = "account") {
                QuakeCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(Icons.Outlined.Person, null, tint = AfetAccent, modifier = Modifier.size(36.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(session?.displayName?.takeIf { it.isNotBlank() } ?: "Misafir",
                                style = MaterialTheme.typography.titleLarge)
                            Text(if (session?.isGuest != false) "Misafir oturumu" else "Hesap oturumu",
                                style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                            session?.city?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                            }
                        }
                    }
                }
            }
            if (onDarkThemeChange != null) {
                item(key = "appearance", contentType = "settings") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Ayarlar", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(darkTheme, role = Role.Switch, onValueChange = onDarkThemeChange)
                                    .heightIn(min = 64.dp)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.DarkMode, contentDescription = null, tint = AfetAccent)
                                Text("Koyu tema", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Switch(checked = darkTheme, onCheckedChange = null)
                            }
                        }
                    }
                }
            }
            if (onServer != null) {
                item(key = "server", contentType = "action") {
                    QuakeCard(onClick = onServer) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.Dns, null, tint = AfetAccent)
                            Column(Modifier.weight(1f)) {
                                Text("Sunucu", style = MaterialTheme.typography.titleMedium)
                                Text(serverName.ifBlank { "Canlı sunucu" }, style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                                Text("İnternet yokken laptopa QR ile bağlan", style = MaterialTheme.typography.bodySmall, color = Zinc500)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
            if (onProvincePackage != null) {
                item(key = "province_package", contentType = "action") {
                    QuakeCard(onClick = onProvincePackage) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.DownloadForOffline, null, tint = AfetAccent)
                            Column(Modifier.weight(1f)) {
                                Text("Çevrimdışı il paketi", style = MaterialTheme.typography.titleMedium)
                                Text("İnternet yokken toplanma alanları ve yakın hizmetler", style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
            if (onChangePassword != null && session != null && !session.isGuest && session.userId.isNotBlank()) {
                item(key = "password", contentType = "action") {
                    QuakeCard(onClick = onChangePassword) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.Lock, null, tint = AfetAccent)
                            Column(Modifier.weight(1f)) {
                                Text("Şifre değiştir", style = MaterialTheme.typography.titleMedium)
                                Text("Diğer cihazlardaki oturumlar kapanır", style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
            if (onLogout != null && session != null && session.userId.isNotBlank()) {
                item(key = "logout", contentType = "action") {
                    androidx.compose.material3.OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                        Text(if (session.isGuest) "Misafir oturumunu kapat" else "Çıkış yap")
                    }
                }
            }
            if (session?.capabilities?.contains("operations.view") == true) {
                item(key = "operations", contentType = "action") {
                    QuakeCard(onClick = onOperations) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.SupportAgent, null, tint = AfetAccent)
                            Column(Modifier.weight(1f)) {
                                Text("Saha operasyonları", style = MaterialTheme.typography.titleMedium)
                                Text("İhbarlar ve gönderim kuyruğu", style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
            item(key = "offline_information", contentType = "information") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Bağlantı kesildiğinde", style = MaterialTheme.typography.titleMedium)
                    Text("SOS ve ihbarların cihazında tutulur. Bağlantı sağlandığında gönderim kendiliğinden yeniden denenir; aynı kayıt iki kez açılmaz. Yerel kayıt, sunucu onayı veya ekip görevlendirmesi anlamına gelmez.",
                        style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Zinc200)
                    Text("Hayati tehlikede 112", style = MaterialTheme.typography.titleMedium)
                    Text("QuakeMind üzerinden bildirim göndermek, acil çağrı merkezini aramanın yerini tutmaz.",
                        style = MaterialTheme.typography.bodyMedium, color = Zinc500)
                }
            }
        }
    }
}
