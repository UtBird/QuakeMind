package com.quakemind.feature.sunucu

import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/**
 * Arka kamerayla QR okur. ML Kit'in uygulamaya gömülü modeli kullanılır
 * (`com.google.mlkit:barcode-scanning`): Google Play hizmetlerinden model
 * indirmez, internetsiz çalışır. Kamera izni çağıran ekranda alınır.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun QrKamera(onKod: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val yasamDongusu = LocalLifecycleOwner.current
    val sonGeriCagri = rememberUpdatedState(onKod)
    val tarayici = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        )
    }
    val saglayiciGelecegi = remember { ProcessCameraProvider.getInstance(context) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { saglayiciGelecegi.get().unbindAll() }
            tarayici.close()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val onizleme = PreviewView(ctx)
            saglayiciGelecegi.addListener({
                val saglayici = saglayiciGelecegi.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(onizleme.surfaceProvider) }
                val analiz = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analiz.setAnalyzer(ContextCompat.getMainExecutor(ctx)) { kare ->
                    val goruntu = kare.image
                    if (goruntu == null) {
                        kare.close()
                        return@setAnalyzer
                    }
                    tarayici.process(InputImage.fromMediaImage(goruntu, kare.imageInfo.rotationDegrees))
                        .addOnSuccessListener { kodlar ->
                            kodlar.firstNotNullOfOrNull { it.rawValue }?.let { sonGeriCagri.value(it) }
                        }
                        .addOnCompleteListener { kare.close() }
                }
                saglayici.unbindAll()
                saglayici.bindToLifecycle(yasamDongusu, CameraSelector.DEFAULT_BACK_CAMERA, preview, analiz)
            }, ContextCompat.getMainExecutor(ctx))
            onizleme
        },
    )
}
