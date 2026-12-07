package com.tinydictation.core

sealed interface PredictionStripOwner {
    data object None : PredictionStripOwner
    data object Autocorrect : PredictionStripOwner
    data object AutoFixUndo : PredictionStripOwner
    data object AiNextWord : PredictionStripOwner
    data object AiCompletion : PredictionStripOwner
}
