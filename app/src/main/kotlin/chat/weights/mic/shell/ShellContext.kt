package chat.weights.mic.shell

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build

/** Match the package name to the shell UID used for recording. From MicMask (GPL-3.0). */
class ShellContext(base: Context) : ContextWrapper(base) {
    override fun getPackageName(): String = SHELL_PKG
    override fun getOpPackageName(): String = SHELL_PKG
    override fun getAttributionSource(): AttributionSource =
        if (Build.VERSION.SDK_INT >= 31) AttributionSource.Builder(ShellAudioRecord.REC_UID).setPackageName(SHELL_PKG).build()
        else super.getAttributionSource()
    override fun getApplicationContext(): Context = this

    companion object {
        const val SHELL_PKG = "com.android.shell"
    }
}
