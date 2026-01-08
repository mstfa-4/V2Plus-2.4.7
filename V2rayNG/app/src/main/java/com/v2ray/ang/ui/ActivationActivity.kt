package com.v2ray.ang.ui

import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.v2ray.ang.R // فرض بر این است که ریسورس‌ها موجودند
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

class ActivationActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_activation) // باید فایل xml آن را بسازید

        val etToken = findViewById<EditText>(R.id.etToken)
        val btnSubmit = findViewById<Button>(R.id.btnSubmit)

        btnSubmit.setOnClickListener {
            val token = etToken.text.toString().trim()
            if (token.isNotEmpty()) {
                checkTokenOnServer(token)
            }
        }
    }

    private fun checkTokenOnServer(token: String) {
        // دریافت شناسه دستگاه
        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        
        // آدرس API شما برای بررسی توکن
        val apiUrl = "https://your-server.com/verify.php?token=$token&hwid=$androidId"

        GlobalScope.launch(Dispatchers.IO) {
            try {
                val url = URL(apiUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                
                val responseCode = conn.responseCode
                val responseText = conn.inputStream.bufferedReader().readText()

                launch(Dispatchers.Main) {
                    // فرض می‌کنیم سرور اگر اوکی باشد کلمه "OK" را برمی‌گرداند
                    if (responseCode == 200 && responseText.trim() == "OK") {
                        MmkvManager.setAppActivated(true, token)
                        Toast.makeText(this@ActivationActivity, "فعال‌سازی موفق بود", Toast.LENGTH_SHORT).show()
                        
                        // رفتن به صفحه اصلی
                        finish() 
                        // چون MainActivity منتظر بود، باید دوباره آن را صدا بزنیم یا فقط finish کنیم اگر در مسیر درست باشد
                        // بهتر است اینجا MainActivity را دوباره استارت کنیم:
                        val intent = android.content.Intent(this@ActivationActivity, MainActivity::class.java)
                        startActivity(intent)
                    } else {
                        Toast.makeText(this@ActivationActivity, "توکن نامعتبر یا منقضی شده است", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) {
                    Toast.makeText(this@ActivationActivity, "خطا در ارتباط با سرور", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    
    // غیرفعال کردن دکمه بازگشت تا کاربر نتواند از این صفحه فرار کند
    override fun onBackPressed() {
        // هیچ کاری نکن (یا اپ را ببند)
        moveTaskToBack(true)
    }
}