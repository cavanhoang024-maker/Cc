package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BrowserScreen
import com.example.ui.MainBrowserViewModel
import com.example.ui.theme.VmosVaultTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VmosVaultTheme {
                val browserViewModel: MainBrowserViewModel = viewModel()
                BrowserScreen(viewModel = browserViewModel)
            }
        }
    }
}
