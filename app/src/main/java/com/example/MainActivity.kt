package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.MyApplicationTheme
import java.io.ByteArrayInputStream

private const val APP_HOST = "appassets.androidplatform.net"
private const val APP_ENTRY_URL = "https://$APP_HOST/assets/index.html"

private data class JsConfirmPrompt(val message: String, val result: JsResult)

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      MyApplicationTheme {
        GajoldobaAdminScreen()
      }
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GajoldobaAdminScreen() {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var canGoBack by remember { mutableStateOf(false) }
  var pendingPermissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }
  var jsConfirmPrompt by remember { mutableStateOf<JsConfirmPrompt?>(null) }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      val request = pendingPermissionRequest
      pendingPermissionRequest = null
      if (request != null) {
        if (granted) {
          request.grant(request.resources)
        } else {
          request.deny()
        }
      }
    }

  BackHandler(enabled = canGoBack) {
    webViewRef?.goBack()
  }

  DisposableEffect(lifecycleOwner, webViewRef) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> webViewRef?.onResume()
        Lifecycle.Event.ON_PAUSE -> webViewRef?.onPause()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      jsConfirmPrompt?.result?.cancel()
      jsConfirmPrompt = null
      pendingPermissionRequest?.deny()
      pendingPermissionRequest = null
      webViewRef?.destroy()
      webViewRef = null
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
  ) { innerPadding ->
    AndroidView(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .imePadding()
          .testTag("admin_webview"),
      factory = { viewContext ->
        WebView(viewContext).apply {
          setBackgroundColor(Color.TRANSPARENT)

          settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(false)
          }

          webViewClient =
            object : WebViewClient() {
              override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
              ): WebResourceResponse? {
                val url = request?.url ?: return null
                if (url.scheme == "https" && url.host == APP_HOST) {
                  return when (url.path) {
                    "/assets/index.html" ->
                      try {
                        WebResourceResponse(
                          "text/html",
                          "UTF-8",
                          viewContext.assets.open("index.html"),
                        )
                      } catch (_: Exception) {
                        null
                      }
                    "/favicon.ico" ->
                      WebResourceResponse(
                        "image/x-icon",
                        null,
                        204,
                        "No Content",
                        emptyMap(),
                        ByteArrayInputStream(ByteArray(0)),
                      )
                    else -> null
                  }
                }
                return null
              }

              override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
              ): Boolean {
                val url = request?.url ?: return false
                if (url.scheme == "https" && url.host == APP_HOST) {
                  return false
                }
                val intent =
                  Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                  viewContext.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                  // Ignore if no handler app is installed
                }
                return true
              }

              override fun onPageFinished(view: WebView?, url: String?) {
                canGoBack = view?.canGoBack() == true
              }
            }

          webChromeClient =
            object : WebChromeClient() {
              override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val wantsCamera =
                  request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (!wantsCamera) {
                  request.deny()
                  return
                }
                val hasCameraPermission =
                  ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                  ) == PackageManager.PERMISSION_GRANTED
                if (hasCameraPermission) {
                  request.grant(request.resources)
                } else {
                  pendingPermissionRequest?.deny()
                  pendingPermissionRequest = request
                  cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
              }

              override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                if (pendingPermissionRequest == request) {
                  pendingPermissionRequest = null
                }
              }

              override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?,
              ): Boolean {
                if (result == null) return false
                jsConfirmPrompt?.result?.cancel()
                jsConfirmPrompt = JsConfirmPrompt(message = message.orEmpty(), result = result)
                return true
              }
            }

          webViewRef = this
          loadUrl(APP_ENTRY_URL)
        }
      },
      update = { webView ->
        canGoBack = webView.canGoBack()
      },
    )
  }

  val activeConfirm = jsConfirmPrompt
  if (activeConfirm != null) {
    AlertDialog(
      onDismissRequest = {
        activeConfirm.result.cancel()
        jsConfirmPrompt = null
      },
      title = { Text(text = stringResource(R.string.dialog_confirm_title)) },
      text = { Text(text = activeConfirm.message) },
      confirmButton = {
        TextButton(
          onClick = {
            activeConfirm.result.confirm()
            jsConfirmPrompt = null
          },
          modifier = Modifier.testTag("confirm_dialog_ok"),
        ) {
          Text(text = stringResource(R.string.dialog_confirm_ok))
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            activeConfirm.result.cancel()
            jsConfirmPrompt = null
          },
          modifier = Modifier.testTag("confirm_dialog_cancel"),
        ) {
          Text(text = stringResource(R.string.dialog_confirm_cancel))
        }
      },
    )
  }
}
