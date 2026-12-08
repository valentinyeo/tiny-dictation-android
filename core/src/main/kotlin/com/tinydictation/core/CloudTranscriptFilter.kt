package com.tinydictation.core

object CloudTranscriptFilter {

    private val SOUND_DESCRIPTIONS = listOf(
        "music(?:\\s+(?:playing|continues))?",
        "applause",
        "laughter",
        "laughing",
        "laughs",
        "silence",
        "inaudible",
        "unintelligible",
        "sigh(?:s|ing)?",
        "cough(?:s|ing)?",
        "cheer(?:s|ing)?",
        "clapping",
        "chuckle(?:s|ing)?",
        "gasp(?:s|ing)?",
        "groan(?:s|ing)?",
        "snoring",
        "bell(?:s)?",
        "buzzing",
        "ringing",
        "beep(?:s|ing)?",
        "static",
        "noise",
        "blank[_ ]audio",
        "crosstalk",
        "throat clearing",
        "clears throat",
        "footsteps",
        "foreign language",
        "speaking foreign"
    )

    private const val SOUND_PREFIX =
        """[\(\[]\s*(?:(?:soft|loud|upbeat|dramatic|background|gentle)\s+)?"""

    private val SOUND_TAG_PATTERN = Regex(
        """$SOUND_PREFIX(?:${SOUND_DESCRIPTIONS.joinToString("|")})\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )

    private val REPEATED_WORD_PATTERN = Regex(
        """\b(\w+)(?:\s+\1){2,}\b""",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_SPACE_PATTERN = Regex("""\s{2,}""")

    private const val PUNCTUATION_ONLY_CHARS = ".,!?;:-()[]"

    fun filter(text: String): String? {
        if (text.isBlank()) return null

        val cleaned = text
            .let { SOUND_TAG_PATTERN.replace(it, " ") }
            .let { REPEATED_WORD_PATTERN.replace(it, "$1") }
            .let { MULTI_SPACE_PATTERN.replace(it, " ") }
            .trim()

        val hasOnlyNoise = cleaned.isBlank() ||
            cleaned.all { it.isWhitespace() || it in PUNCTUATION_ONLY_CHARS }

        return if (hasOnlyNoise) null else cleaned
    }
}
