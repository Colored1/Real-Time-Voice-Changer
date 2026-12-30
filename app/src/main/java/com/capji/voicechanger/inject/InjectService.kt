package com.capji.voicechanger.inject

import android.content.Context
import androidx.annotation.Keep
import kotlin.system.exitProcess

/** Shizuku "user service": this class runs in its own process as the shell user. */
@Keep
class InjectService() : IInjectService.Stub() {
    @Keep
    constructor(@Suppress("UNUSED_PARAMETER") context: Context) : this()

    private var injector: MicInjector? = null

    @Synchronized
    override fun start(params: FloatArray): String = try {
        val current = injector ?: MicInjector(ShellEnvironment.context()).also { injector = it }
        current.start(params)
    } catch (t: Throwable) {
        "${t.javaClass.simpleName}: ${t.message}"
    }

    @Synchronized
    override fun stop() {
        injector?.stop()
    }

    override fun setParams(params: FloatArray) {
        injector?.setParams(params)
    }

    override fun meter(): FloatArray = injector?.meter() ?: FloatArray(0)

    override fun destroy() {
        stop()
        exitProcess(0)
    }
}
