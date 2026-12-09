package com.personal.omnistore.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.personal.omnistore.core.AuthParsing
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

/** Shows Google's own sign-in page and returns the one-time token it sets as a cookie. */
class GoogleLoginActivity : ComponentActivity() {
    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                val view = remember {
                    WebView(this).also { web ->
                        webView = web
                        web.layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        web.settings.javaScriptEnabled = true
                        web.settings.domStorageEnabled = true
                        web.settings.allowFileAccess = false
                        web.settings.allowContentAccess = false
                        web.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                request.url.scheme != "https"
                        }
                        // Start signed out so an earlier attempt cannot be picked up.
                        CookieManager.getInstance().removeAllCookies { web.loadUrl(SIGN_IN_URL) }
                    }
                }
                BackHandler { if (view.canGoBack()) view.goBack() else finish() }
                // The page can keep spinning after "I agree", so watch the cookie instead of page loads.
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(700)
                        val token = AuthParsing.oauthToken(CookieManager.getInstance().getCookie(SIGN_IN_URL))
                        if (token != null) {
                            // The page shows which account signed in; if it cannot be read, Settings asks.
                            var email: String? = null
                            for (attempt in 1..5) {
                                email = readEmail(view)
                                if (email != null) break
                                delay(400)
                            }
                            setResult(RESULT_OK, Intent().putExtra(EXTRA_EMAIL, email.orEmpty()).putExtra(EXTRA_TOKEN, token))
                            finish()
                            break
                        }
                    }
                }
                Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { finish() }) { Text("Cancel") }
                        Text("Sign in, then tap I agree", color = Color.Black)
                    }
                    AndroidView(factory = { view }, modifier = Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }

    private suspend fun readEmail(web: WebView): String? = suspendCancellableCoroutine { continuation ->
        web.evaluateJavascript(
            "(function(){var e=document.getElementById('profileIdentifier');return e?(e.innerText||e.innerHTML):null;})();",
        ) { continuation.resume(AuthParsing.email(it)) }
    }

    override fun onDestroy() {
        if (isFinishing) CookieManager.getInstance().removeAllCookies(null)
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_EMAIL = "email"
        const val EXTRA_TOKEN = "oauth_token"
        private const val SIGN_IN_URL = "https://accounts.google.com/EmbeddedSetup"

        fun intent(context: Context): Intent = Intent(context, GoogleLoginActivity::class.java)
    }
}
