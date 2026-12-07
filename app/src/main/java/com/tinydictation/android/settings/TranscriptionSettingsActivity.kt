package com.tinydictation.android.settings

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.tinydictation.android.R
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager

class TranscriptionSettingsActivity : AppCompatActivity() {

    private lateinit var preferenceManager: PreferenceManager

    private lateinit var providerDropdown: AutoCompleteTextView
    private lateinit var modelDropdown: AutoCompleteTextView

    private lateinit var layoutAutoDetect: View
    private lateinit var autoDetectSwitch: MaterialSwitch

    private lateinit var saveButton: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_transcription_settings)

        preferenceManager = PreferenceManager(this)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }

        initViews()
        loadSettings()
        setupClickListeners()
    }

    private fun initViews() {
        providerDropdown = findViewById(R.id.actvProvider)
        modelDropdown = findViewById(R.id.actvModel)

        layoutAutoDetect = findViewById(R.id.layoutAutoDetect)
        autoDetectSwitch = findViewById(R.id.switchAutoDetect)

        saveButton = findViewById(R.id.btnSave)

        setupProviderDropdown()
    }

    private fun loadSettings() {
        autoDetectSwitch.isChecked = preferenceManager.getAutoDetectLanguage()
    }

    private fun setupClickListeners() {
        autoDetectSwitch.setOnCheckedChangeListener { _, isChecked ->
            preferenceManager.setAutoDetectLanguage(isChecked)
            DebugLog.i("Auto-detect language: $isChecked")
        }

        saveButton.setOnClickListener {
            saveSettings()
        }
    }

    private fun setupProviderDropdown() {
        val providers = listOf(
            "Deepgram" to PreferenceManager.UNIFIED_DEEPGRAM,
            "Cohere Transcribe 2" to PreferenceManager.UNIFIED_COHERE
        )
        val displayNames = providers.map { it.first }
        val adapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, displayNames)
        providerDropdown.setAdapter(adapter)

        val currentProvider = preferenceManager.getUnifiedProvider()
        val currentIndex = providers.indexOfFirst { it.second == currentProvider }
        providerDropdown.setText(providers[if (currentIndex >= 0) currentIndex else 0].first, false)

        updateProviderUI(currentProvider)

        providerDropdown.setOnItemClickListener { _, _, position, _ ->
            val selected = providers[position]
            preferenceManager.setUnifiedProvider(selected.second)
            updateProviderUI(selected.second)
            DebugLog.i("Provider changed to: ${selected.second}")
        }
    }

    private fun updateProviderUI(provider: String) {
        updateModelDropdown(provider)
        updateAutoDetectVisibility()
    }

    private fun updateModelDropdown(provider: String) {
        val models = when (provider) {
            PreferenceManager.UNIFIED_COHERE -> listOf(
                "cohere-transcribe-2.0 (Best)" to PreferenceManager.COHERE_TRANSCRIBE_2,
                "cohere-transcribe-2.0-nano (Fast)" to PreferenceManager.COHERE_TRANSCRIBE_2_NANO
            )
            PreferenceManager.UNIFIED_DEEPGRAM -> listOf(
                "nova-3 (Best)" to PreferenceManager.DEEPGRAM_NOVA_3,
                "nova-2 (Default)" to PreferenceManager.DEEPGRAM_NOVA_2
            )
            else -> emptyList()
        }

        if (models.isEmpty()) return

        val displayNames = models.map { it.first }
        val adapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, displayNames)
        modelDropdown.setAdapter(adapter)

        val isCohere = provider == PreferenceManager.UNIFIED_COHERE
        val currentModel = if (isCohere) {
            preferenceManager.getCohereModel()
        } else {
            preferenceManager.getDeepgramModel()
        }
        val currentIndex = models.indexOfFirst { it.second == currentModel }
        modelDropdown.setText(displayNames[if (currentIndex >= 0) currentIndex else 0], false)

        modelDropdown.setOnItemClickListener { _, _, position, _ ->
            val selectedModel = models[position].second
            if (isCohere) {
                preferenceManager.setCohereModel(selectedModel)
            } else {
                preferenceManager.setDeepgramModel(selectedModel)
            }
            updateAutoDetectVisibility()
            DebugLog.i("Model changed to: $selectedModel")
        }
    }

    private fun updateAutoDetectVisibility() {
        val supportsAutoDetect = preferenceManager.currentProviderSupportsAutoDetect()
        layoutAutoDetect.visibility = if (supportsAutoDetect) View.VISIBLE else View.GONE
    }

    private fun saveSettings() {
        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}
