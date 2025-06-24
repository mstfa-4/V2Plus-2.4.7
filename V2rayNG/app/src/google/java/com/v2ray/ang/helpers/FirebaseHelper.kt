// File: V2rayNG/app/src/google/java/com/v2ray/ang/helpers/FirebaseHelper.kt
package com.v2ray.ang.helpers

import android.util.Log
import com.google.firebase.installations.FirebaseInstallations

object FirebaseHelper {
    fun getInstallationId() {
        FirebaseInstallations.getInstance().id.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Log.d("Firebase-IAM", "Installation ID: ${task.result}")
            } else {
                Log.e("Firebase-IAM", "Unable to get Installation ID")
            }
        }
    }
}
