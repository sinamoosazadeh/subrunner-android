package ir.subrunner.engine

import android.content.Context
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import ir.subrunner.BuildConfig
import java.io.File

/**
 * One-time native engine initialisation, required in *every* process that touches libbox
 * (main, :vpn and :tester each have their own static state).
 */
object LibboxBootstrap {

    @Volatile
    private var initialized = false

    @Synchronized
    fun ensure(context: Context, source: String) {
        if (initialized) return
        val application = context.applicationContext
        val basePath = File(application.filesDir, "libbox").apply { mkdirs() }
        val options = SetupOptions()
        options.basePath = basePath.absolutePath
        options.workingPath = application.filesDir.absolutePath
        options.tempPath = application.cacheDir.absolutePath
        options.debug = BuildConfig.DEBUG
        options.logMaxLines = 2000
        options.crashReportSource = source
        options.appVersion = BuildConfig.VERSION_CODE.toString()
        options.appMarketingVersion = BuildConfig.VERSION_NAME
        options.fixAndroidStack = true
        options.platformMetadata = org.json.JSONObject().apply {
            put("os", "Android ${android.os.Build.VERSION.RELEASE}")
            put("sdk", android.os.Build.VERSION.SDK_INT)
            put("manufacturer", android.os.Build.MANUFACTURER)
            put("model", android.os.Build.MODEL)
        }.toString()
        Libbox.setup(options)
        initialized = true
    }

    fun version(): String = runCatching { Libbox.version() }.getOrDefault("unknown")
}
