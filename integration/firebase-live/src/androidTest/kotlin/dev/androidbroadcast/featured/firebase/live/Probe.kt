package dev.androidbroadcast.featured.firebase.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import java.io.File
import com.google.firebase.remoteconfig.BuildConfig as FirebaseBuild

private const val PACKAGE = "dev.androidbroadcast.featured.firebase.live"

internal class Probe(
    val context: Context,
    val sdk: FirebaseRemoteConfig,
    val live: Boolean,
    private val activity: ActivityScenario<ProbeActivity>,
) {
    fun report(message: String) {
        status(message)
        activity.onActivity { it.show(message) }
    }
}

private fun status(message: String) {
    val result = Bundle().apply { putString("featured375", message) }
    InstrumentationRegistry.getInstrumentation().sendStatus(2, result)
}

internal suspend fun openSession(remote: RemoteConfig): Featured =
    withTimeout(60_000) { Featured.create { provider(remote) } }.also { session ->
        session.initializationError?.let {
            session.close()
            throw it
        }
    }

private fun readOptions(
    context: Context,
    token: String,
    live: Boolean,
): FirebaseOptions {
    val file = File(context.noBackupFilesDir, "featured-run.json")
    val options =
        try {
            JSONObject(file.readText())
        } finally {
            check(file.delete()) { "Cannot remove one-shot configuration" }
        }
    check(options.getString("token") == token && options.getBoolean("live") == live)
    check(options.getString("package") == PACKAGE)
    if (!live) {
        return FirebaseOptions.Builder().setApplicationId(PACKAGE).build()
    }
    return FirebaseOptions
        .Builder()
        .setApplicationId(options.getString("appId"))
        .setProjectId(options.getString("project"))
        .setGcmSenderId(options.getString("sender"))
        .setApiKey(options.getString("apiKey"))
        .build()
}

internal fun runProbe(
    online: Boolean,
    restart: Boolean = false,
    test: suspend Probe.() -> Unit,
) {
    val arguments = InstrumentationRegistry.getArguments()
    val mode = arguments.getString("featuredMode")
    val token = arguments.getString("featuredRun").orEmpty()
    assumeTrue(mode == "live" || mode == "rehearse")
    assumeTrue(token.matches(Regex("[a-f0-9]{32}")))
    val live = mode == "live"
    check(online == (live && !restart))
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    check(context.packageName == PACKAGE)
    val internet = context.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
    check(internet == online) { "Unexpected INTERNET permission" }
    val receipt = File(context.noBackupFilesDir, "featured-complete")
    if (restart) {
        val prior = receipt.readLines()
        check(prior.first() == token && prior.last().toInt() != Process.myPid()) { "Missing fresh process" }
    } else {
        check(!receipt.exists()) { "Expected a clean install" }
    }
    status(
        "mode=$mode api=${Build.VERSION.SDK_INT} firebase-config=${FirebaseBuild.VERSION_NAME} INTERNET=$internet pid=${Process.myPid()}",
    )
    val options = readOptions(context, token, live)
    ActivityScenario.launch(ProbeActivity::class.java).use { activity ->
        val firebase = FirebaseApp.initializeApp(context, options)
        try {
            val probe = Probe(context, FirebaseRemoteConfig.getInstance(firebase), live, activity)
            runBlocking { withTimeout(if (online) 720_000L else 60_000L) { probe.test() } }
        } catch (failure: Throwable) {
            // No SDK messages or project configuration in the host transcript.
            val reason = failure.message?.takeIf { it.matches(Regex("(SDK origin|SDK value|candidate|value|source) featured_375_[a-z]+")) }
            status("FAILED ${failure.javaClass.simpleName} ${reason.orEmpty()}")
            throw failure
        } finally {
            firebase.delete()
        }
    }
    if (!restart) receipt.writeText("$token\n${Process.myPid()}")
    status("PASS $mode ${if (restart) "restart" else "scenario"} $token")
}
