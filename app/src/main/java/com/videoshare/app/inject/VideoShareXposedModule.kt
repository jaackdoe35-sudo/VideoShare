package com.videoshare.app.inject

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.params.OutputConfiguration
import android.view.Surface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface

class VideoShareXposedModule : XposedModule() {
    private var context: Context? = null
    private var decoder: VideoFrameEngine? = null
    private var dummyTexture: SurfaceTexture? = null
    private var dummySurface: Surface? = null

    private val targets = setOf(
        "com.whatsapp",
        "com.google.android.apps.meetings",
        "com.microsoft.teams"
    )

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        super.onPackageReady(param)
        if (!targets.contains(param.packageName)) return
        try {
            val attach = Class.forName("android.content.ContextWrapper", false, param.classLoader)
                .getDeclaredMethod("attachBaseContext", Context::class.java)
            hook(attach).intercept { chain ->
                val result = chain.proceed()
                context = chain.thisObject as? Context
                decoder = context?.let { VideoFrameEngine(it) }
                result
            }
            hookOutputConfiguration(param)
        } catch (t: Throwable) {
            log("VideoShare init failed: ${t.message}")
        }
    }

    private fun hookOutputConfiguration(param: XposedModuleInterface.PackageReadyParam) {
        val clazz = param.classLoader.loadClass("android.hardware.camera2.params.OutputConfiguration")
        for (constructor in clazz.declaredConstructors) {
            val types = constructor.parameterTypes
            if (types.size != 1 || types[0] != Surface::class.java) continue
            hook(constructor).intercept { chain ->
                val original = chain.args.firstOrNull() as? Surface ?: return@intercept chain.proceed()
                if (!original.isValid() || !hasSelectedVideo()) return@intercept chain.proceed()
                try {
                    ensureDummy()
                    decoder?.start(original)
                    val args = chain.args.toArray()
                    args[0] = dummySurface
                    log("Camera2 preview diverted to VideoShare")
                    chain.proceed(args)
                } catch (t: Throwable) {
                    log("Camera2 diversion failed: ${t.message}")
                    chain.proceed()
                }
            }
        }
    }

    private fun ensureDummy() {
        if (dummySurface?.isValid == true) return
        dummyTexture?.release()
        dummyTexture = SurfaceTexture(0)
        dummyTexture?.setDefaultBufferSize(16, 16)
        dummySurface = Surface(dummyTexture)
    }

    private fun hasSelectedVideo(): Boolean = try {
        val c = context ?: return false
        c.contentResolver.query(android.net.Uri.parse("content://com.videoshare.app.provider/selected"), null, null, null, null)?.use { it.count > 0 } ?: false
    } catch (_: Throwable) { false }

    private fun log(message: String) {
        try { log("[VideoShare] $message") } catch (_: Throwable) {}
    }
}
