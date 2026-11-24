package com.lzx21.schedule.ui.importer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.ui.theme.ScheduleTheme
import com.lzx21.schedule.ScheduleApplication

class BitImportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        val viewModel = ViewModelProvider(this, viewModelFactory {
            initializer { BitImportViewModel(container.timetables, container.settings) }
        })[BitImportViewModel::class.java]
        setContent {
            ScheduleTheme {
                BitImportScreen(viewModel = viewModel, onClose = ::finish)
            }
        }
    }
}
