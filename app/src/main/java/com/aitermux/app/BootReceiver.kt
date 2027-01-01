package com.aitermux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** يشغّل خدمة الإبقاء (والربط الذاتي) بعد إعادة تشغيل الهاتف أو تحديث التطبيق. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { ContextCompat.startForegroundService(c, Intent(c, KeepAliveService::class.java)) }
    }
}
