package com.tinydictation.android.service

import android.text.InputType
import android.view.inputmethod.EditorInfo

object EditorPrivacy {

    fun allowsCloudText(inputType: Int, imeOptions: Int): Boolean {
        val blocksLearning = imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        val blocksSuggestions = inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when {
            blocksLearning || blocksSuggestions -> false
            (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT ->
                variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
                    variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
                    variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER ->
                variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> true
        }
    }

    fun readTextIfAllowed(inputType: Int, imeOptions: Int, readText: () -> String?): String? {
        return if (allowsCloudText(inputType, imeOptions)) readText() else null
    }
}
