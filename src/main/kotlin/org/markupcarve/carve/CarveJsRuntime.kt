package org.markupcarve.carve

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import org.graalvm.polyglot.Engine
import org.graalvm.polyglot.Source

@Service(Service.Level.APP)
internal class CarveJsRuntime : Disposable {
    private var disposed = false
    private val engineHolder = lazy {
        Engine.newBuilder("js")
            .option("engine.WarnInterpreterOnly", "false")
            .build()
    }
    val engine: Engine
        get() = synchronized(this) {
            check(!disposed) { "Carve JS runtime is disposed" }
            engineHolder.value
        }

    val bundleSource: Source? by lazy {
        CarveJsRuntime::class.java.getResourceAsStream("/js/carve.iife.js")
            ?.bufferedReader()
            ?.use {
                val script = it.readText()
                if (script.isEmpty()) null
                else Source.newBuilder("js", script, "carve.iife.js").cached(true).build()
            }
    }

    override fun dispose() {
        synchronized(this) {
            if (disposed) return
            disposed = true
            if (engineHolder.isInitialized()) engineHolder.value.close(true)
        }
    }
}
