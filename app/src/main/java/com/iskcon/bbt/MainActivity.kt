package com.iskcon.bbt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.iskcon.bbt.ui.navigation.BbtNav
import com.iskcon.bbt.ui.theme.BbtTheme
import com.iskcon.bbt.ui.theme.NavyDeep

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BbtTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxSize(), color = NavyDeep) {
                    BbtNav()
                }
            }
        }
    }
}
