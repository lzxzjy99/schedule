package com.lzx21.schedule.ui.messageimport

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.ui.events.EventEditorViewModel
import com.lzx21.schedule.ui.theme.ScheduleTheme

open class MessageImportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        val model = ViewModelProvider(this, viewModelFactory { initializer {
            MessageImportViewModel(container.messages, container.analyzeMessages, container.events, container.aiSettings)
        } })[MessageImportViewModel::class.java]
        val editor = ViewModelProvider(this, viewModelFactory { initializer {
            EventEditorViewModel(model.editorRepository) { model.saved() }
        } })[EventEditorViewModel::class.java]
        model.startKnown = { editor.state.value?.startConfirmed == true }
        setContent { ScheduleTheme { Content(model, editor, container.settings) } }
    }

    @Composable
    protected open fun Content(model: MessageImportViewModel, editor: EventEditorViewModel, settings: SettingsRepository) {
        MessageImportScreen(model, editor, settings, onBack = { finish() })
    }
}
