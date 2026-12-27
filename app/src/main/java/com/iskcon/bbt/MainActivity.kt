package com.iskcon.bbt

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iskcon.bbt.ui.screens.live.LiveScreen
import com.iskcon.bbt.ui.theme.BbtTheme

class MainActivity : ComponentActivity() {
    /** A notification was tapped while the app is open: the cart and everything typed stays. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Push.take(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) Push.take(intent)
        setContent {
            BbtTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        LiveScreen()
                    }
                    // The test build always shows it is not the live app.
                    if (BuildConfig.ENV == "staging") {
                        Surface(
                            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 2.dp),
                            shape = RoundedCornerShape(50), color = Color(0xFFE0661A).copy(alpha = 0.92f)
                        ) {
                            Text(
                                "TEST SERVER", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
