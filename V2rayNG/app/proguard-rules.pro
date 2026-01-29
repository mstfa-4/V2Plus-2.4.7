# ----------------------------------------------------------------------------
# قوانین پیش‌فرض و جلوگیری از هشدارهای کتابخانه‌های جانبی (OkHttp و غیره)
# ----------------------------------------------------------------------------
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.bouncycastle.jsse.provider.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# ----------------------------------------------------------------------------
# قوانین مخصوص V2rayNG برای جلوگیری از بروز خطا در نسخه Release
# ----------------------------------------------------------------------------

# 1. حفظ کلاس‌های DTO (مدل‌های داده):
# این مهم‌ترین بخش است. کلاس SubscriptionItem و سایر کلاس‌هایی که در Gson استفاده می‌شوند
# نباید تغییر نام داده شوند تا اطلاعات اشتراک به درستی ذخیره و بازیابی شود.
-keep class com.v2ray.ang.dto.** { *; }

# 2. حفظ اینترفیس‌های Retrofit:
# متدهای ارتباط با سرور نباید تغییر نام داده شوند.
-keep interface com.v2ray.ang.repository.** { *; }

# 3. حفظ اطلاعات Generic و Annotationها برای Gson:
# کتابخانه Gson برای سریال‌سازی به این اطلاعات نیاز دارد.
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# 4. (اختیاری) حفظ کلاس‌های مدیریت داده اگر از Reflection استفاده می‌کنند
-keep class com.v2ray.ang.handler.** { *; }
