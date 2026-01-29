package com.v2ray.ang.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.databinding.ActivityActivationBinding
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.dto.SubscriptionItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ActivationActivity : BaseActivity() {

    private lateinit var binding: ActivityActivationBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        // حتما اولین خط باشد
        super.onCreate(savedInstanceState)
        
        binding = ActivityActivationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportActionBar?.hide()

        binding.btnSubmit.setOnClickListener {
            val token = binding.etToken.text.toString().trim()
            if (token.isNotEmpty()) {
                binding.tvError.visibility = View.GONE
                checkTokenOnServer(token)
            } else {
                showError(getString(R.string.activation_msg_empty))
            }
        }

        binding.etToken.setOnKeyListener { _, _, _ ->
            binding.tvError.visibility = View.GONE
            false
        }
    }

    private fun checkTokenOnServer(token: String) {
        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        val baseUrl = getString(R.string.activation_base_url)
        
        // اصلاح لینک (جلوگیری از دو علامت سوال)
        val separator = if (baseUrl.contains("?")) "&" else "?"
        val fullUrl = "$baseUrl${separator}token=$token&hwid=$androidId"

        setLoading(true)

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = URL(fullUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.requestMethod = "GET"
                // درخواست JSON
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", "V2RayManager")

                val responseCode = conn.responseCode
                
                val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream?.bufferedReader()?.use { it.readText() }?.trim() ?: "{}"

                withContext(Dispatchers.Main) {
                    setLoading(false)
                    
                    try {
                        val json = JSONObject(responseText)
                        val isSuccess = json.optBoolean("success", false)
                        val message = json.optString("message", "")
                        
                        if (responseCode == 200 && isSuccess) {
                            // 1. فعال‌سازی در برنامه
                            MmkvManager.setAppActivated(true, token)
                            
                            // 2. افزودن خودکار لینک اشتراک
                            // لینک اشتراک را بر اساس ساختار سایت خود تنظیم کنید
                            // مثلا: http://site.com/?token=XYZ
                            // اینجا ما از همان fullUrl یا یک فرمت خاص استفاده میکنیم
                            // فرض میکنیم لینک اشتراک جداگانه است:
                            val subUrl = getString(R.string.activation_base_url).split("?")[0] + "?token=" + token
                            importSubscription(subUrl, "Premium Sub")

                            Toast.makeText(this@ActivationActivity, R.string.activation_msg_success, Toast.LENGTH_LONG).show()
                            startActivity(Intent(this@ActivationActivity, MainActivity::class.java))
                            finish()
                        } else {
                            val errorMsg = when (message) {
                                "INVALID_TOKEN" -> getString(R.string.activation_msg_invalid)
                                "ALREADY_USED" -> getString(R.string.activation_msg_used)
                                "MISSING_PARAMS" -> "اطلاعات ناقص است"
                                else -> "خطا: $message"
                            }
                            showError(errorMsg)
                        }

                    } catch (e: Exception) {
                        e.printStackTrace()
                        if (responseCode == 404) {
                            showError("خطای ۴۰۴: آدرس API اشتباه است")
                        } else {
                            showError("خطای پاسخ سرور: $responseText")
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    setLoading(false)
                    showError("Connection Error: ${e.message}")
                }
            }
        }
    }

    private fun importSubscription(url: String, remark: String) {
        try {
            val subItem = SubscriptionItem()
            subItem.remarks = remark
            subItem.url = url
            subItem.enabled = true
            
            // --- بخش اصلاح شده ---
            // استفاده از encodeSubscription به جای importSubscription
            // ارسال رشته خالی برای ایجاد خودکار شناسه (UUID)
            MmkvManager.encodeSubscription("", subItem)
            // ---------------------
            
        } catch (e: Exception) {
            e.printStackTrace()
            // خطا در افزودن اشتراک، اما فعال‌سازی انجام شده است
        }
    }

    private fun showError(msg: String) {
        binding.tvError.text = msg
        binding.tvError.visibility = View.VISIBLE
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
