package com.josefo.screenrec

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.josefo.screenrec.ui.SettingsScreen
import com.josefo.screenrec.ui.theme.ScreenRecTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScreenRecTheme {
                SettingsScreen()
            }
        }
    }
}
