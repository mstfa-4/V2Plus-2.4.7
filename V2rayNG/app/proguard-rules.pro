# ----------------------------------------------------------------------------
# قوانین ضروری برای V2rayNG
# ----------------------------------------------------------------------------

# 1. حفظ کلاس‌های مدل داده (بسیار حیاتی برای Gson و ذخیره‌سازی اشتراک‌ها)
-keep class com.v2ray.ang.dto.** { *; }

# 2. حفظ اینترفیس‌های ارتباط با شبکه
-keep interface com.v2ray.ang.repository.** { *; }

# 3. تنظیمات عمومی Gson برای جلوگیری از خطای سریال‌سازی
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# 4. جلوگیری از هشدارهای کتابخانه‌های جانبی (موجود در فایل فعلی شما)
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.bouncycastle.jsse.provider.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
