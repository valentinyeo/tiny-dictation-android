package com.tinydictation.android.util

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DebugLogTypedTextExportTest {

    @BeforeEach
    fun clearLog() {
        DebugLog.clear()
    }

    @Test
    fun typedTextChannelsAndSelectedKeysStayOutOfExport() {
        val markers = listOf("PRIVATE_TYPED_657", "PRIVATE_DICTATED_657", "PRIVATE_CLIPBOARD_657")
        val messages = listOf(
            "DictationKeyboardService: Claude command inserted",
            "DictationKeyboardService: A key popup selected",
            "DictationKeyboardService: Punctuation popup selected"
        )
        val serviceDirPath = "src/main/java/com/tinydictation/android/service"
        val serviceDir = listOf(File(serviceDirPath), File("app/$serviceDirPath"))
            .first { it.isDirectory }
        val source = serviceDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .flatMap { it.readLines().asSequence() }
            .toList()
        val logCalls = source.map { it.trim() }.filter { line ->
            listOf("Claude command", "A key popup selected", "Punctuation popup selected").any {
                line.startsWith("DebugLog.d(\"DictationKeyboardService: $it")
            }
        }

        assertEquals(messages.map { "DebugLog.d(\"$it\")" }.sorted(), logCalls.sorted())
        logCalls.zip(markers).forEach { (call, marker) ->
            val message = call.removePrefix("DebugLog.d(\"").removeSuffix("\")")
            DebugLog.d(message, marker)
        }
        DebugLog.i("Dictated transcript", markers[1])
        DebugLog.w("Clipboard content", markers[2])
        DebugLog.e("Sentence correction", markers[0])
        DebugLog.i("Model ready for dictation")

        val exported = DebugLog.exportLog()

        markers.forEach { marker -> assertFalse(exported.contains(marker), marker) }
        messages.forEach { message -> assertFalse(exported.contains(message), message) }
        assertFalse(exported.contains("Model ready for dictation"))
    }
}
