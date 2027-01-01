package io.github.leonardroepcke.gallery

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.leonardroepcke.gallery.ui.Home
import io.github.leonardroepcke.moss.ui.MossTheme

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) link = searchIn(intent)
        setContent { Root { Home(gallery, link) { link = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        link = searchIn(intent)
    }

    override fun onStart() {
        super.onStart()
        gallery.refresh()
    }

    private fun searchIn(intent: Intent): String? {
        val data = intent.data
        if (intent.action != Intent.ACTION_VIEW || data?.scheme != "moss" || data.isOpaque) return null
        return data.getQueryParameter("query").orEmpty()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Root(content: @Composable () -> Unit) = MossTheme { Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) { content() } }
