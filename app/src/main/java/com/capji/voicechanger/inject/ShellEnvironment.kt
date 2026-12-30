package com.capji.voicechanger.inject

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Looper
import android.os.Process

private const val SHELL = "com.android.shell"

/**
 * The injector runs as the "shell" user (started by Shizuku). Android checks
 * that the package name matches that user, so present ourselves as the shell.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
object ShellEnvironment {
    fun context(): Context {
        if (Looper.myLooper() == null) Looper.prepare()
        val threadClass = Class.forName("android.app.ActivityThread")
        val thread = threadClass.getMethod("currentActivityThread").invoke(null)
            ?: threadClass.getMethod("systemMain").invoke(null)
        val system = threadClass.getMethod("getSystemContext").invoke(thread) as Context
        // Android 10 and 11 read the package name from the ActivityThread.
        runCatching {
            val bindClass = Class.forName("android.app.ActivityThread\$AppBindData")
            val constructor = bindClass.getDeclaredConstructor().apply { isAccessible = true }
            val data = constructor.newInstance()
            bindClass.getDeclaredField("appInfo").apply { isAccessible = true }
                .set(data, ApplicationInfo().apply { packageName = SHELL })
            threadClass.getDeclaredField("mBoundApplication").apply { isAccessible = true }.set(thread, data)
        }
        return ShellContext(system)
    }

    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = SHELL
        override fun getOpPackageName() = SHELL
        override fun getApplicationContext(): Context = this

        @TargetApi(31)
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(SHELL).build()
    }
}
