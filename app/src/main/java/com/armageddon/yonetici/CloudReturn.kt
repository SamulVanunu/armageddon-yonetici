package com.armageddon.yonetici

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Bulut girişi bitince tarayıcı buraya döner; sonucu iletip açık olan pencereyi öne getirir. */
class CloudReturn : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.data?.let { (application as App).clouds.returned(it) }
        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.CLOUD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
