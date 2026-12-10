package com.quakemind.feature.server

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Android 17 (SDK 37) yerel ağa (192.168.x.x, laptop sunucusu) bağlanmak için çalışma zamanı izni
 * ister; SDK 37'yi hedefleyen uygulama izinsiz bağlanamaz. Samsung A55'te (Android 17) bulundu,
 * emülatörde (Android 36) görünmüyordu. İzin "Yakındaki cihazlar" grubundadır.
 */
const val YEREL_AG_IZNI = "android.permission.ACCESS_LOCAL_NETWORK"

fun yerelAgIzniGerekli(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(YEREL_AG_IZNI) != PackageManager.PERMISSION_GRANTED
