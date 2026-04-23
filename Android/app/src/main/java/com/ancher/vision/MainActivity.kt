package com.ancher.vision

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.rememberNavController
import com.ancher.vision.ui.navigation.AppNavGraph
import com.ancher.vision.ui.theme.VisionTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VisionTheme(darkTheme = true) {
                val navController = rememberNavController()
                AppNavGraph(navController = navController)
            }
        }
    }
}
