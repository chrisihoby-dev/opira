package org.opira.book

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

class DeepLinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Forward the deep link intent to MainActivity
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            data = intent.data
            action = intent.action
            intent.extras?.let { putExtras(it) }
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(launchIntent)
        finish()
    }
}
