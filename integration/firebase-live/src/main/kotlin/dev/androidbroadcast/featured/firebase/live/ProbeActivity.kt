package dev.androidbroadcast.featured.firebase.live

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/** Real-time Remote Config needs a foreground application during both manual publishes. */
class ProbeActivity : Activity() {
    private lateinit var message: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        message =
            TextView(this).apply {
                gravity = Gravity.CENTER
                textSize = 22f
                setPadding(32, 32, 32, 32)
            }
        setContentView(message)
    }

    fun show(status: String) {
        message.text = status
    }
}
