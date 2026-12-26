package probe.app

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import probe.selection

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val enabled = intent.getBooleanExtra("enabled", false)
        setContentView(TextView(this).apply { text = runBlocking { selection(enabled) } })
    }
}
