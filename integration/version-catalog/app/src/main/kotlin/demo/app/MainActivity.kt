package demo.app

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import demo.reader.showBanner
import dev.androidbroadcast.featured.Featured
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope.launch {
            Featured.create().use { featured ->
                val summary = "Banner enabled = ${featured.configValues.showBanner()}"
                setContentView(TextView(this@MainActivity).apply { text = summary })
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
