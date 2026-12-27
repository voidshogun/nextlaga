package com.example.eplmatchcenter.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.eplmatchcenter.ui.theme.EplMatchCenterTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EplMatchCenterTheme {
                EplMatchCenterApp()
            }
        }
    }
}
