package com.lzx21.schedule.ui.importer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.ui.theme.ScheduleTheme

class BitImportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        val viewModel = ViewModelProvider(this, viewModelFactory {
            initializer {
                BitImportViewModel(
                    repository = container.timetables,
                    settings = container.settings,
                    fetchDirect = container.fetcher::fetch,
                    initialReview = container.refresher.pendingReview.value,
                    onSavedClearReview = container.refresher::clearPendingReview,
                )
            }
        })[BitImportViewModel::class.java]
        setContent {
            ScheduleTheme {
                BitImportScreen(
                    viewModel = viewModel,
                    onOpenVerification = {
                        startActivity(Intent(this, SchoolVerificationActivity::class.java))
                        finish()
                    },
                    onClose = ::finish,
                )
            }
        }
    }
}
