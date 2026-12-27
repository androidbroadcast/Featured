package example.checkout

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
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
                val values = featured.configValues
                val summary = "Limit ${values.getMaxItems()} · checkout ${values.isNewCheckoutEnabled()}"
                setContentView(
                    TextView(this@MainActivity).apply {
                        text = summary
                        gravity = Gravity.CENTER
                    },
                )
                Log.i("Checkout", "FEATURED_R8_CONTROL_368")
                if (values.isRestrictedEnabled()) showRestrictedCheckout()
            }
        }
    }

    private fun showRestrictedCheckout() {
        Toast.makeText(this, "FEATURED_R8_GUARDED_368", Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
