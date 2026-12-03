package com.lostnfound.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lostnfound.app.ui.AppRoot
import com.lostnfound.app.ui.theme.LostnFoundTheme
import dagger.hilt.android.AndroidEntryPoint

/** The app's only Activity. Every screen is a composable inside it. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LostnFoundTheme {
                AppRoot()
            }
        }
    }
}
