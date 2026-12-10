package com.quakemind.feature.report

import com.quakemind.core.model.NlpAnalysis
import com.quakemind.feature.location.DeviceLocationFix

data class ReportUiState(
    val isSubmitting: Boolean = false,
    val lastTrackingCode: String? = null,
    /** Gönderilen ihbarın kuyruk durumu; ekran "ulaştı" ya da "bekliyor" der (telefon testi, 10 Aralık). */
    val delivery: com.quakemind.core.model.SyncStatus? = null,
    val submissionError: String? = null,
    val syncWarning: String? = null,
    val locationFix: DeviceLocationFix? = null,
    val isLocating: Boolean = false,
    val locationError: String? = null,
    /** Metin modelinin sonucu (G-02). Yalnız [analyzedText] ile aynı metne aittir. */
    val analysis: NlpAnalysis? = null,
    val analyzedText: String? = null,
    val currentText: String = "",
    val isAnalyzing: Boolean = false,
    val analysisError: String? = null,
    /** Gönderilen ihbarın incelemeyle mi gittiği (başarı ekranında yazılır). */
    val sentWithAnalysis: Boolean = false,
    val sentKind: String? = null,
) {
    /** Sonuç ekrandaki metne ait mi; değiştiyse ihbara bağlanmaz (sunucu 409 verirdi). */
    val analysisFresh: Boolean
        get() = analysis?.analysisId != null && analyzedText == currentText.trim()
}
