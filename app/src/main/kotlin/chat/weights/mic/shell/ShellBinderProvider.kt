package chat.weights.mic.shell

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import chat.weights.mic.ShellLink

/** Accept one microphone binder from shell or root. The returned token tracks the app's lifetime. */
class ShellBinderProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val uid = Binder.getCallingUid()
        if (uid != ShellAudioRecord.SHELL_UID && uid != 0 || method != "binder") return null
        val b = extras?.getBinder("binder") ?: return null
        if (!ShellLink.offer(b)) return null
        return Bundle().apply { putBinder("token", ShellLink.token) }
    }

    override fun onCreate() = true
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
