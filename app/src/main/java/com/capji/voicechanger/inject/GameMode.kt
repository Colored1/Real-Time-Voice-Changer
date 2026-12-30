package com.capji.voicechanger.inject

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

/** App side of the game mode: talks to Shizuku and the injector process. */
object GameMode {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    enum class Status { READY, NOT_RUNNING, NO_PERMISSION }

    @Volatile var service: IInjectService? = null
        private set
    private var connection: ServiceConnection? = null
    private var args: Shizuku.UserServiceArgs? = null

    fun status(): Status = runCatching {
        when {
            !Shizuku.pingBinder() || Shizuku.isPreV11() -> Status.NOT_RUNNING
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> Status.NO_PERMISSION
            else -> Status.READY
        }
    }.getOrDefault(Status.NOT_RUNNING)

    fun requestPermission(onResult: (Boolean) -> Unit) {
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                Shizuku.removeRequestPermissionResultListener(this)
                onResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        Shizuku.requestPermission(7)
    }

    /** [onResult] receives "" on success; [onLost] is called if the injector dies. */
    fun start(context: Context, params: FloatArray, onResult: (String) -> Unit, onLost: () -> Unit) {
        @Suppress("DEPRECATION")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        val newArgs = Shizuku.UserServiceArgs(ComponentName(context.packageName, InjectService::class.java.name))
            .daemon(false)
            .processNameSuffix("inject")
            .version(version)
        val newConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val remote = IInjectService.Stub.asInterface(binder) ?: return onResult("no service")
                service = remote
                thread {
                    val error = runCatching { remote.start(params) }.getOrElse { it.message ?: "failed" }
                    onResult(error)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
                onLost()
            }
        }
        args = newArgs
        connection = newConnection
        runCatching { Shizuku.bindUserService(newArgs, newConnection) }
            .onFailure { onResult(it.message ?: "bind failed") }
    }

    fun stop() {
        runCatching { service?.stop() }
        val currentArgs = args
        val currentConnection = connection
        service = null
        args = null
        connection = null
        if (currentArgs != null && currentConnection != null) {
            runCatching { Shizuku.unbindUserService(currentArgs, currentConnection, true) }
        }
    }
}
