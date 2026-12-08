package com.tinydictation.android.util

import com.tinydictation.core.CloudTranscriptFilter

object TranscriptionFilter {

    fun filter(text: String): String? {
        return CloudTranscriptFilter.filter(text)
    }

    fun isLikelyHallucination(text: String): Boolean {
        return CloudTranscriptFilter.filter(text) == null
    }
}
