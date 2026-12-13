package chat.weights.mic.shell

import android.content.AttributionSource
import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Process

/**
 * Runs as shell under Shizuku, su or adb. The app's binder controls the lifetime of this process.
 * From MicMask ShellMain (GPL-3.0, Taocrypt/MicMask@532fc47).
 */
object ShellMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val pkg = args[0]
        println("vmic start uid=${Process.myUid()} pid=${Process.myPid()} pkg=$pkg")
        // getRegistration, setContext and the AudioManager(Context) constructor are hidden APIs.
        val vm = Class.forName("dalvik.system.VMRuntime")
        vm.getMethod("setHiddenApiExemptions", Array<String>::class.java).invoke(vm.getMethod("getRuntime").invoke(null), arrayOf("L"))
        Looper.prepareMainLooper()
        val at = Class.forName("android.app.ActivityThread")
        val sys = at.getMethod("getSystemContext").invoke(at.getMethod("systemMain").invoke(null)) as Context
        val mic = VirtualMic(sys.createPackageContext(pkg, Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY))
        // Release the audio policy and restore the accessibility list on exit.
        Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); exit(mic) }
        val token = providerCall("$pkg.shellbinder", "binder", null, Bundle().apply { putBinder("binder", mic) })?.getBinder("token")
        if (token == null) { println("vmic: the app refused the binder (one is alive already)"); exit(mic) }
        else token.linkToDeath({ println("vmic: app process died"); exit(mic) }, 0)
        unrestrict(pkg)
        println("vmic ready")
        Looper.loop()
    }

    // Keep the WebRTC session alive during device idle.
    private fun unrestrict(pkg: String) {
        val p = ProcessBuilder("/system/bin/dumpsys", "deviceidle", "whitelist", "+$pkg").redirectErrorStream(true).start()
        println("vmic: " + p.inputStream.bufferedReader().readText().trim())
        p.waitFor()
    }

    private fun exit(mic: VirtualMic) {
        mic.stop()
        System.out.flush()
        Process.killProcess(Process.myPid())
    }

    // A system Context would identify itself as android, which the provider rejects for the shell UID.
    fun providerCall(authority: String, method: String, arg: String?, extras: Bundle?): Bundle? {
        val amBinder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "activity") as IBinder
        val am = Class.forName("android.app.IActivityManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, amBinder)!!
        val token = Binder()
        val get = am.javaClass.methods.first { it.name == "getContentProviderExternal" }
        val holder = (if (get.parameterTypes.size == 4) get.invoke(am, authority, 0, token, "vmic") else get.invoke(am, authority, 0, token))
            ?: error("provider $authority not found")
        val provider = holder.javaClass.getField("provider").get(holder)!!
        try {
            // Shorter overloads set the authority to "unknown".
            val call = provider.javaClass.methods.filter { it.name == "call" && it.parameterTypes.lastOrNull() == Bundle::class.java }
                .maxBy { it.parameterTypes.size }
            val pt = call.parameterTypes
            val a = arrayOfNulls<Any>(pt.size)
            // Only the final three parameters (method, arg, extras) are stable across versions.
            a[pt.size - 1] = extras
            a[pt.size - 2] = arg
            a[pt.size - 3] = method
            var strings = 0
            for (i in 0 until pt.size - 3) a[i] = when {
                // AttributionSource is unavailable before Android 12.
                pt[i].name == "android.content.AttributionSource" ->
                    AttributionSource.Builder(Process.myUid()).setPackageName(ShellContext.SHELL_PKG).build()
                pt[i] == String::class.java ->
                    if (strings++ == 0 && pt.size - 3 >= 2 && pt[0] == String::class.java && pt[1] == String::class.java) ShellContext.SHELL_PKG else authority
                else -> null
            }
            return call.invoke(provider, *a) as Bundle?
        } finally {
            runCatching { am.javaClass.methods.first { it.name == "removeContentProviderExternalAsUser" }.invoke(am, authority, token, 0) }
                .recoverCatching { am.javaClass.methods.first { it.name == "removeContentProviderExternal" }.invoke(am, authority, token) }
        }
    }
}
