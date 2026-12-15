package com.babylog.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.babylog.app.ui.BabyTheme
import com.babylog.app.ui.Root

class MainActivity : ComponentActivity() {
    companion object { @Volatile var visible = false }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BabyTheme { Root() } }
    }
    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { super.onStop(); visible = false }
}
