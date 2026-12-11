package com.quakemind.feature.auth.password

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.statusBarsPadding
import com.quakemind.core.designsystem.AfetCrimson
import com.quakemind.core.designsystem.QuakeCard
import com.quakemind.core.designsystem.ScreenHeader
import com.quakemind.core.designsystem.Zinc600

data class PasswordChangeActions(
    val onCurrent: (String) -> Unit,
    val onNew: (String) -> Unit,
    val onRepeat: (String) -> Unit,
    val onSubmit: () -> Unit,
    val onLogout: () -> Unit,
    val onBack: (() -> Unit)?,
)

/**
 * [mandatory]: hesap geçici şifreyle açılmış; değiştirmeden geri dönülemez, yalnız çıkış yapılabilir.
 * Değilse profilden açılan isteğe bağlı değişim.
 */
@Composable
fun PasswordChangeScreen(
    state: PasswordChangeUiState,
    mandatory: Boolean,
    email: String,
    actions: PasswordChangeActions,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ScreenHeader(
            title = if (mandatory) "Şifreni değiştir" else "Şifre değiştir",
            subtitle = if (mandatory) "Geçici şifreyle devam edilemez" else "Hesabının şifresi",
            onBack = if (mandatory) null else actions.onBack,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "form") {
                QuakeCard {
                    Text(
                        if (mandatory) {
                            "Bu hesap koordinatörün verdiği geçici şifreyle açıldı. Sunucu, şifre değişmeden başka hiçbir işleme izin vermez."
                        } else {
                            "Şifre değişince bu hesabın diğer cihazlardaki oturumları kapanır; bu cihazda oturum açık kalır."
                        },
                        fontSize = 14.sp, color = Zinc600,
                    )
                    if (email.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Hesap: $email", fontSize = 13.sp, color = Zinc600)
                    }
                    Spacer(Modifier.height(12.dp))
                    PasswordField(state.current, actions.onCurrent, if (mandatory) "Geçici şifre" else "Şu anki şifre", ImeAction.Next)
                    PasswordField(state.new, actions.onNew, "Yeni şifre (en az 8 karakter)", ImeAction.Next)
                    PasswordField(state.repeat, actions.onRepeat, "Yeni şifre tekrar", ImeAction.Done)
                    state.error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, fontSize = 14.sp, color = AfetCrimson)
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = actions.onSubmit,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(if (state.isBusy) "Değiştiriliyor..." else "Şifreyi değiştir")
                    }
                    if (mandatory) {
                        TextButton(onClick = actions.onLogout, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()) {
                            Text("Çıkış yap")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, ime: ImeAction) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ime),
        modifier = Modifier.fillMaxWidth(),
    )
}
