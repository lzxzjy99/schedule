package com.lzx21.schedule.messages

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.activity.viewModels
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.messageimport.MessageInput
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.ui.events.EventEditorViewModel
import com.lzx21.schedule.ui.agenda.DeadlineEditorViewModel
import com.lzx21.schedule.ui.messageimport.MessageImportActivity
import com.lzx21.schedule.ui.messageimport.MessageImportViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class TjuMessageInboxActivity : MessageImportActivity() {
    private val automation get() = (application as ScheduleApplication).container.chatNotifications
    private val deadlines by viewModels<DeadlineEditorViewModel> {
        viewModelFactory { initializer { DeadlineEditorViewModel((application as ScheduleApplication).container.deadlines) } }
    }

    override fun onResume() {
        super.onResume()
        automation.refresh()
    }

    @Composable
    override fun Content(model: MessageImportViewModel, editor: EventEditorViewModel, settings: SettingsRepository) {
        val shared = if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(MessageInput.MAX_CHARS)
        } else null
        TjuMessageInboxScreen(model, editor, settings, automation, deadlines, shared.orEmpty(),
            onPermission = { startActivity(automation.settings.systemSettings()) }, onBack = ::finish)
    }
}
