package com.ultron.assistant

object UltronBus {
    @Volatile var mode: String = "idle"
    @Volatile var label: String = "Tap Start Ultron"
    @Volatile var busy: Boolean = false
}
