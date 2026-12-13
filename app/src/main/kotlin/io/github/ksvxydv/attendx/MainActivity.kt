package io.github.ksvxydv.attendx

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.github.ksvxydv.attendx.ui.navigation.AttendXNavShell
import io.github.ksvxydv.attendx.ui.theme.AttendXTheme

/** Single-activity host for the AttendX Compose navigation shell. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AttendXTheme {
                AttendXNavShell()
            }
        }
    }
}
