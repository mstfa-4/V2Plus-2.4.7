package com.v2ray.ang.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.databinding.ActivityActivationBinding
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

// حتما باید از BaseActivity ارث بری کند
class ActivationActivity : BaseActivity() {

    private lateinit var binding: ActivityActivationBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // این خط برای جلوگیری از کرش احتمالی در برخی نسخه‌های بایندینگ
        binding = ActivityActivationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // مخفی کردن اکشن بار برای زیبایی بیشتر
        supportActionBar?.hide()

        // تنظیم لیسنر دکمه
        binding.btnSubmit.setOnClickListener {
            val token = binding.etToken.text.toString().trim()
            if (token.isNotEmpty()) {
                checkTokenOnServer(token)
            } else {
                binding.layoutToken.error = getString(R.string.activation_msg_empty)
            }
        }

        // حذف ارور وقتی کاربر تایپ می‌کند
        binding.etToken.setOnKeyListener { _, _, _ ->
            binding.layoutToken.error = null
            false
        }
    }

    private fun checkTokenOnServer(token: String) {
        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        val baseUrl = getString(R.string.activation_base_url)
        val separator = if (baseUrl.contains("?")) "&" else "?"
        
        val fullUrl = "$baseUrl${separator}token=$token&hwid=$androidId"

        setLoading(true)

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = URL(fullUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.requestMethod = "GET"
                
                val responseCode = conn.responseCode
                val responseText = conn.inputStream.bufferedReader().readText().trim()

                withContext(Dispatchers.Main) {
                    setLoading(false)
                    if (responseCode == 200 && responseText == "OK") {
                        MmkvManager.setAppActivated(true, token)
                        Toast.makeText(this@ActivationActivity, R.string.activation_msg_success, Toast.LENGTH_LONG).show()
                        
                        val intent = Intent(this@ActivationActivity, MainActivity::class.java)
                        startActivity(intent)
                        finish()
                    } else {
                        val errorMsg = when (responseText) {
                            "INVALID_TOKEN" -> getString(R.string.activation_msg_invalid)
                            "ALREADY_USED" -> getString(R.string.activation_msg_used)
                            "MISSING_PARAMS" -> getString(R.string.activation_msg_incomplete)
                            else -> getString(R.string.activation_msg_error)
                        }
                        binding.layoutToken.error = errorMsg
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace() // چاپ خطا در لاگ برای بررسی فنی
                withContext(Dispatchers.Main) {
                    setLoading(false)
                    // نمایش متن دقیق تکنیکال خطا به جای پیام کلی
                    val exactError = e.message ?: e.toString()
                    showError("Error Details: $exactError")
                }
            }
        }
    }

    private fun setLoading(isLoading: Boolean) {
        binding.btnSubmit.isEnabled = !isLoading
        binding.etToken.isEnabled = !isLoading
        binding.btnSubmit.text = if (isLoading) getString(R.string.activation_checking) else getString(R.string.activation_btn)
    }
    
    // جلوگیری از دکمه بازگشت
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    // این تابع را به انتهای کلاس ActivationActivity اضافه کنید
    private fun showError(msg: String) {
        // اگر از TextInputLayout استفاده می‌کنید (کد قبلی):
        binding.layoutToken.error = msg
        
        // نکته: اگر لی‌اوت را تغییر دادید و از TextView ساده (tvError) استفاده می‌کنید، کد بالا را پاک کرده و این را بگذارید:
        // binding.tvError.text = msg
        // binding.tvError.visibility = android.view.View.VISIBLE
    }
}
