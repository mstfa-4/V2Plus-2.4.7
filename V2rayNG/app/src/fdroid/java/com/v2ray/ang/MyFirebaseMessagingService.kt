package com.v2ray.ang

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * این یک کلاس جایگزین (stub) برای بیلد F-Droid است.
 * این کلاس هیچ کاری انجام نمی‌دهد و فقط برای این است که بیلد با موفقیت انجام شود
 * چون فایل AndroidManifest.xml به این سرویس ارجاع می‌دهد.
 */
class MyFirebaseMessagingService : Service() {
    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
