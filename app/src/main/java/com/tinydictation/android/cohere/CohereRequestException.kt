package com.tinydictation.android.cohere

import com.tinydictation.android.transcription.TranscriptionError
import java.io.IOException

class CohereRequestException(val error: TranscriptionError) : IOException(error.message)
