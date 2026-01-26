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

class ActivationActivity : BaseActivity() {

    private lateinit var binding: ActivityActivationBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityActivationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // عنوان صفحه را مخفی کن تا دیزاین تمام صفحه تمیزتر باشد (اختیاری)
        supportActionBar?.hide()

        binding.btnSubmit.setOnClickListener {
            val token = binding.etToken.text.toString().trim()
            if (token.isNotEmpty()) {
                checkTokenOnServer(token)
            } else {
                binding.layoutToken.error = getString(R.string.activation_msg_empty)
            }
        }
        
        // حذف ارور وقتی کاربر شروع به تایپ میکند
        binding.etToken.setOnKeyListener { _, _, _ ->
            binding.layoutToken.error = null
            false
        }
    }

    private fun checkTokenOnServer(token: String) {
        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        
        // دریافت لینک از strings.xml
        val baseUrl = getString(R.string.activation_base_url)
        val fullUrl = "$baseUrl?token=$token&hwid=$androidId"

        // تغییر وضعیت UI به حالت لودینگ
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
                        // موفقیت
                        MmkvManager.setAppActivated(true, token)
                        Toast.makeText(this@ActivationActivity, R.string.activation_msg_success, Toast.LENGTH_LONG).show()
                        
                        val intent = Intent(this@ActivationActivity, MainActivity::class.java)
                        startActivity(intent)
                        finish()
                    } else {
                        // مدیریت خطاها بر اساس پاسخ سرور
                        val errorMsg = when (responseText) {
                            "INVALID_TOKEN" -> getString(R.string.activation_msg_invalid)
                            "ALREADY_USED" -> getString(R.string.activation_msg_used)
                            "MISSING_PARAMS" -> getString(R.string.activation_msg_incomplete)
                            else -> getString(R.string.activation_msg_error) + ": $responseText"
                        }
                        binding.layoutToken.error = errorMsg
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    setLoading(false)
                    Toast.makeText(this@ActivationActivity, getString(R.string.activation_msg_error), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun setLoading(isLoading: Boolean) {
        binding.btnSubmit.isEnabled = !isLoading
        binding.etToken.isEnabled = !isLoading
        binding.btnSubmit.text = if (isLoading) getString(R.string.activation_checking) else getString(R.string.activation_btn)
    }

    override fun onBackPressed() {
        moveTaskToBack(true)
    }
}