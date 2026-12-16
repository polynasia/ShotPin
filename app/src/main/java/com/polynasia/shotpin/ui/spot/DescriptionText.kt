package com.polynasia.shotpin.ui.spot

object DescriptionText {
    /** Appends dictated text so that repeated voice input adds to the description. */
    fun append(current: String, dictated: String): String {
        val addition = dictated.trim()
        if (addition.isEmpty()) return current
        val base = current.trimEnd()
        return if (base.isEmpty()) addition else "$base $addition"
    }
}
