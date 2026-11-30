package com.lzx21.schedule.messages

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import com.lzx21.schedule.domain.messageimport.MessageDraft

internal fun pasteBatchFinished(drafts: List<MessageDraft>, id: String): Boolean {
    val batch = drafts.filter { it.batchId == id }
    return batch.any { it.savedEventId != null } && batch.all { it.savedEventId != null || it.ignored }
}

internal fun ClipData.singlePlainText(): String? {
    if (itemCount != 1 || !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return null
    return getItemAt(0).text?.toString()
}

internal fun ClipboardManager.clearUsedText(timestamp: Long, text: String) {
    val clip = primaryClip ?: return
    if (clip.description.timestamp != timestamp || clip.singlePlainText() != text) return
    if (Build.VERSION.SDK_INT >= 28) clearPrimaryClip() else setPrimaryClip(ClipData.newPlainText("", ""))
}
