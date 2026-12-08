package com.tinydictation.android.service.keyboard

import android.os.IBinder
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.tinydictation.android.service.AutocorrectManager

interface KeyboardHost {
    fun inputConnection(): InputConnection?
    fun editorInfo(): EditorInfo?
    fun windowToken(): IBinder?
    fun allowsCloudText(): Boolean
    fun readEditorText(readText: () -> String?): String?
    fun isTerminalApp(): Boolean
    fun isUrlField(): Boolean
    fun autocorrectManager(): AutocorrectManager?
    fun commitText(text: String): Boolean
    fun trackTypedText(text: String)
    fun internalBufferText(): String
    fun replaceInternalBuffer(text: String)
    fun sendKeyEvent(keyCode: Int)
}
