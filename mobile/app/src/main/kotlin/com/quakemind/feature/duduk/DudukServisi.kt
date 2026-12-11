package com.quakemind.feature.duduk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.quakemind.MainActivity
import com.quakemind.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Düdüğü çalan ön plan hizmeti (J-202). Enkaz altındaki kişi telefonu bırakınca ekran kapanır;
 * ses ekran kapalıyken de sürsün diye hizmette çalar. Bildirimde "Durdur" düğmesi var.
 *
 * Ses alarm kanalından çalar (medya sesi kısık olsa da duyulsun). Başlarken alarm sesi en yükseğe
 * alınır, durunca eski düzeyine döner [T]. Süre sınırı yok: kişi kurtarılana dek çalabilir.
 */
class DudukServisi : Service() {

    private var parca: AudioTrack? = null
    private var eskiDuzey: Int? = null
    private var ayarlananDuzey: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DURDUR) {
            durdurVeKapat()
            return START_NOT_STICKY
        }
        if (parca != null) return START_NOT_STICKY
        val tur = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, BILDIRIM_ID, bildirim(), tur)
        sesiAc()
        cal()
        _caliyor.value = true
        return START_NOT_STICKY
    }

    private fun cal() {
        val ornekler = DudukSesi.dongu()
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(DudukSesi.ORNEKLEME_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(ornekler.size * 2)
            .build()
        t.write(ornekler, 0, ornekler.size)
        t.setLoopPoints(0, ornekler.size, -1)
        t.play()
        parca = t
    }

    private fun sesiAc() {
        val ses = getSystemService(AudioManager::class.java) ?: return
        runCatching {
            val en = ses.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val simdi = ses.getStreamVolume(AudioManager.STREAM_ALARM)
            if (simdi < en) {
                ses.setStreamVolume(AudioManager.STREAM_ALARM, en, 0)
                eskiDuzey = simdi
                ayarlananDuzey = en
            }
        }
    }

    private fun durdurVeKapat() {
        parca?.let { runCatching { it.stop() }; it.release() }
        parca = null
        // Kullanıcı çalarken sesi kendisi değiştirdiyse dokunma (telefon testi, 10 Aralık: 15'e
        // çıkan ses elle 5'e indirildi; eski 10'a dönmek kullanıcının seçimini ezerdi).
        val ses = getSystemService(AudioManager::class.java)
        val eski = eskiDuzey
        if (ses != null && eski != null &&
            runCatching { ses.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrNull() == ayarlananDuzey
        ) {
            runCatching { ses.setStreamVolume(AudioManager.STREAM_ALARM, eski, 0) }
        }
        eskiDuzey = null
        ayarlananDuzey = null
        _caliyor.value = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (parca != null) durdurVeKapat()
        _caliyor.value = false
        super.onDestroy()
    }

    private fun bildirim(): Notification {
        val yonetici = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && yonetici?.getNotificationChannel(KANAL) == null) {
            yonetici?.createNotificationChannel(
                NotificationChannel(KANAL, "Düdük", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Düdük çalarken görünür; buradan durdurulur."
                    setSound(null, null)
                },
            )
        }
        val ac = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val durdur = PendingIntent.getService(
            this, 1, Intent(this, DudukServisi::class.java).setAction(DURDUR),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, KANAL)
            .setSmallIcon(R.drawable.ic_duduk)
            .setContentTitle("Düdük çalıyor")
            .setContentText("Üç kısa ses, 2,5 sn'de bir. Ekip sesi duyup yerini bulabilir.")
            .setOngoing(true)
            .setContentIntent(ac)
            .addAction(0, "Durdur", durdur)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()
    }

    companion object {
        private const val KANAL = "duduk"
        private const val BILDIRIM_ID = 4202
        private const val DURDUR = "com.quakemind.duduk.DURDUR"
        private val _caliyor = MutableStateFlow(false)
        val caliyor: StateFlow<Boolean> = _caliyor.asStateFlow()

        fun baslat(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, DudukServisi::class.java))

        fun durdur(context: Context) {
            if (_caliyor.value) context.startService(Intent(context, DudukServisi::class.java).setAction(DURDUR))
        }
    }
}
