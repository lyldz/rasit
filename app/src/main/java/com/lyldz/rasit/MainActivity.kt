package com.lyldz.rasit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.lyldz.rasit.ui.RasitApp
import com.lyldz.rasit.ui.RasitViewModel
import com.lyldz.rasit.ui.RasitViewModelFactory

class MainActivity : ComponentActivity() {

    private val viewModel: RasitViewModel by viewModels { RasitViewModelFactory(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RasitApp(viewModel)
        }
    }
}
