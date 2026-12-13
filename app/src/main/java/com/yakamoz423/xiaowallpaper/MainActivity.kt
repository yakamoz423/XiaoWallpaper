package com.yakamoz423.xiaowallpaper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yakamoz423.xiaowallpaper.ui.XiaoAppUi
import com.yakamoz423.xiaowallpaper.ui.theme.XiaoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            XiaoTheme {
                XiaoAppUi()
            }
        }
    }
}
