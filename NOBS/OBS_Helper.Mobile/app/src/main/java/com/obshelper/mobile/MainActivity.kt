package com.obshelper.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.obshelper.mobile.ui.AppRoot
import com.obshelper.mobile.ui.theme.ObsHelperTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as MobileApp).graph
        setContent {
            ObsHelperTheme {
                Root(graph)
            }
        }
    }

    @Composable
    private fun Root(graph: com.obshelper.mobile.di.AppGraph) {
        Surface(modifier = Modifier.fillMaxSize()) {
            AppRoot(graph)
        }
    }
}
