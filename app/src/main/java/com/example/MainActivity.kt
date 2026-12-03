package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.JsDialogRequest
import com.example.ui.MainViewModel
import com.example.ui.theme.AmberSecondary
import com.example.ui.theme.BlueAccent
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.NavyPrimary
import com.example.util.ExcelFileManager
import com.example.web.AndroidWebBridge
import com.example.web.WebBridgeHelper
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private val viewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#172554")),
      navigationBarStyle = SystemBarStyle.light(AndroidColor.WHITE, AndroidColor.LTGRAY),
    )

    setContent {
      MyApplicationTheme {
        HouseholdWebHostScreen(
          viewModel = viewModel,
          onFinishApp = { finish() },
        )
      }
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HouseholdWebHostScreen(
  viewModel: MainViewModel,
  onFinishApp: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
  var lastBackPressMs by remember { mutableLongStateOf(0L) }

  // Native SAF File Picker for Excel import (<input type="file">)
  val filePickerLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
      val callback = pendingFileCallback
      pendingFileCallback = null
      if (callback != null) {
        if (uri != null) {
          callback.onReceiveValue(arrayOf(uri))
        } else {
          callback.onReceiveValue(null)
        }
      }
    }

  // Native SAF CreateDocument fallback for Android < 10 when exporting Excel
  val createDocumentLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
      )
    ) { destUri: Uri? ->
      val bytes = uiState.pendingLegacySaveBytes
      viewModel.clearLegacyPendingSave()
      if (destUri != null && bytes != null) {
        scope.launch {
          ExcelFileManager.writeBytesToUri(context, destUri, bytes)
            .onSuccess { viewModel.showStatusMessage("Đã lưu tệp Excel thành công!") }
            .onFailure { viewModel.showStatusMessage("Không thể lưu tệp vào thư mục đã chọn.") }
        }
      }
    }

  LaunchedEffect(uiState.pendingLegacySaveBytes, uiState.pendingLegacyFileName) {
    val fileName = uiState.pendingLegacyFileName
    if (uiState.pendingLegacySaveBytes != null && fileName != null) {
      createDocumentLauncher.launch(fileName)
    }
  }

  LaunchedEffect(uiState.statusMessage) {
    val msg = uiState.statusMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.consumeStatusMessage()
    }
  }

  fun handleBackAction() {
    val wv = webViewRef
    if (wv == null) {
      onFinishApp()
      return
    }
    wv.evaluateJavascript("(function(){ return window.__handleAndroidBack ? window.__handleAndroidBack() : false; })();") { result ->
      if (result == "true") return@evaluateJavascript
      if (wv.canGoBack()) {
        wv.goBack()
      } else {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
          onFinishApp()
        } else {
          lastBackPressMs = now
          viewModel.showStatusMessage("Nhấn Quay lại lần nữa để thoát ứng dụng")
        }
      }
    }
  }

  BackHandler { handleBackAction() }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NavyPrimary),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = {
      SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier.navigationBarsPadding().padding(bottom = 60.dp),
      )
    },
    bottomBar = {
      BottomControlBar(
        isWideMode = uiState.isWideMode,
        hasExportedFile = uiState.lastExportedExcel != null,
        onBackClick = { handleBackAction() },
        onReloadClick = {
          webViewRef?.reload()
          viewModel.showStatusMessage("Đang tải lại dữ liệu...")
        },
        onToggleWideMode = {
          val nextWide = viewModel.toggleWideMode()
          webViewRef?.evaluateJavascript(
            "window.__setAndroidWideMode && window.__setAndroidWideMode($nextWide);",
            null,
          )
          viewModel.showStatusMessage(
            if (nextWide) "Đã bật chế độ Bảng rộng (thu phóng bảng 18 cột)"
            else "Đã chuyển về chế độ Di động",
          )
        },
        onOpenLastExport = { viewModel.showExportDialog() },
      )
    },
  ) { innerPadding ->
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .background(NavyPrimary)
          .statusBarsPadding()
          .padding(bottom = innerPadding.calculateBottomPadding())
          .imePadding()
    ) {
      // Offline notification banner
      AnimatedVisibility(
        visible = !isOnline,
        enter = expandVertically(),
        exit = shrinkVertically(),
      ) {
        Surface(
          color = Color(0xFF92400E),
          contentColor = Color.White,
          modifier = Modifier.fillMaxWidth().testTag("offline_banner"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Filled.WifiOff,
                contentDescription = "Ngoại tuyến",
                modifier = Modifier.size(18.dp),
                tint = AmberSecondary,
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = stringResource(R.string.offline_banner),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
            TextButton(
              onClick = { webViewRef?.reload() },
              modifier = Modifier.testTag("offline_retry_button"),
            ) {
              Text(
                text = stringResource(R.string.retry),
                color = AmberSecondary,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }

      // Page loading progress bar
      if (uiState.loadProgress in 1..99) {
        LinearProgressIndicator(
          progress = { uiState.loadProgress / 100f },
          modifier = Modifier.fillMaxWidth().height(3.dp),
          color = AmberSecondary,
          trackColor = NavyPrimary,
        )
      }

      // Main WebView Container
      Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFFF1F5F9))) {
        AndroidView(
          modifier = Modifier.fillMaxSize().testTag("main_webview"),
          factory = { ctx ->
            WebView(ctx).apply {
              layoutParams =
                ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT,
                  ViewGroup.LayoutParams.MATCH_PARENT,
                )

              settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
              }

              val currentWebView = this
              CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(currentWebView, true)
              }

              addJavascriptInterface(
                AndroidWebBridge(
                  context = ctx,
                  onSaveExcelBase64 = { base64Data, fileName, mimeType ->
                    viewModel.handleExcelBase64Export(base64Data, fileName, mimeType)
                  },
                  onClipboardCopied = { msg -> viewModel.showStatusMessage(msg) },
                ),
                "AndroidBridge",
              )

              webViewClient =
                object : WebViewClient() {
                  override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                  ): Boolean {
                    val targetUrl = request?.url?.toString() ?: return false
                    if (
                      targetUrl.startsWith("file:///android_asset/") ||
                        targetUrl.startsWith("about:") ||
                        targetUrl.startsWith("javascript:")
                    ) {
                      return false
                    }
                    runCatching {
                      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                      ctx.startActivity(intent)
                    }
                    return true
                  }

                  override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    viewModel.onPageFinished()
                    view?.evaluateJavascript(
                      WebBridgeHelper.buildInjectedBootstrapJs(viewModel.uiState.value.isWideMode),
                      null,
                    )
                  }
                }

              webChromeClient =
                object : WebChromeClient() {
                  override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    viewModel.onProgressChanged(newProgress)
                  }

                  override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?,
                  ): Boolean {
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = filePathCallback
                    return try {
                      filePickerLauncher.launch(
                        arrayOf(
                          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                          "application/vnd.ms-excel",
                          "text/csv",
                          "text/comma-separated-values",
                          "*/*",
                        )
                      )
                      true
                    } catch (e: Exception) {
                      pendingFileCallback = null
                      false
                    }
                  }

                  override fun onJsAlert(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?,
                  ): Boolean {
                    viewModel.showJsDialog(
                      JsDialogRequest(
                        title = "Thông báo",
                        message = message.orEmpty(),
                        isConfirm = false,
                        onConfirm = {
                          result?.confirm()
                          viewModel.dismissJsDialog()
                        },
                        onCancel = {
                          result?.cancel()
                          viewModel.dismissJsDialog()
                        },
                      )
                    )
                    return true
                  }

                  override fun onJsConfirm(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?,
                  ): Boolean {
                    viewModel.showJsDialog(
                      JsDialogRequest(
                        title = "Xác nhận",
                        message = message.orEmpty(),
                        isConfirm = true,
                        onConfirm = {
                          result?.confirm()
                          viewModel.dismissJsDialog()
                        },
                        onCancel = {
                          result?.cancel()
                          viewModel.dismissJsDialog()
                        },
                      )
                    )
                    return true
                  }
                }

              loadUrl("file:///android_asset/app.html")
              webViewRef = this
            }
          },
          update = { webView -> webViewRef = webView },
        )
      }
    }
  }

  // Exported Excel Success Dialog (Open or Share immediately)
  val exportedExcel = uiState.lastExportedExcel
  if (uiState.showExportDialog && exportedExcel != null) {
    AlertDialog(
      onDismissRequest = { viewModel.dismissExportDialog() },
      icon = {
        Icon(
          imageVector = Icons.Filled.CheckCircle,
          contentDescription = "Xuất thành công",
          tint = EmeraldSuccess,
          modifier = Modifier.size(36.dp),
        )
      },
      title = {
        Text(
          text = "Xuất tệp Excel thành công",
          fontWeight = FontWeight.Bold,
          style = MaterialTheme.typography.titleMedium,
        )
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = exportedExcel.fileName,
            fontWeight = FontWeight.Bold,
            color = NavyPrimary,
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            text =
              if (exportedExcel.savedToDownloads) {
                "Đã lưu vào thư mục Tải xuống (Downloads/QuanLyHoDan). Bạn có thể mở hoặc chia sẻ ngay:"
              } else {
                "Bạn có thể mở xem ngay bằng ứng dụng bảng tính hoặc chia sẻ qua Zalo / Email:"
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.dismissExportDialog()
            runCatching {
                context.startActivity(ExcelFileManager.createOpenFileIntent(exportedExcel.shareUri))
              }
              .onFailure {
                viewModel.showStatusMessage(
                  "Không tìm thấy ứng dụng đọc Excel trên máy. Hãy dùng nút Chia sẻ!"
                )
              }
          },
          colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess),
          modifier = Modifier.testTag("export_open_button"),
        ) {
          Icon(
            imageVector = Icons.Filled.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.action_open_file), fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = {
              viewModel.dismissExportDialog()
              runCatching {
                context.startActivity(
                  ExcelFileManager.createShareFileIntent(
                    exportedExcel.shareUri,
                    exportedExcel.fileName,
                  )
                )
              }
            },
            modifier = Modifier.testTag("export_share_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Share,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_share_file))
          }
          TextButton(
            onClick = { viewModel.dismissExportDialog() },
            modifier = Modifier.testTag("export_close_button"),
          ) {
            Text("Đóng")
          }
        }
      },
    )
  }

  // Native JS Alert / Confirm Dialog
  val jsDialog = uiState.jsDialog
  if (jsDialog != null) {
    AlertDialog(
      onDismissRequest = jsDialog.onCancel,
      title = { Text(text = jsDialog.title, fontWeight = FontWeight.Bold) },
      text = { Text(text = jsDialog.message) },
      confirmButton = {
        Button(onClick = jsDialog.onConfirm) { Text("Đồng ý") }
      },
      dismissButton =
        if (jsDialog.isConfirm) {
          { TextButton(onClick = jsDialog.onCancel) { Text("Hủy") } }
        } else {
          null
        },
    )
  }
}

@Composable
private fun BottomControlBar(
  isWideMode: Boolean,
  hasExportedFile: Boolean,
  onBackClick: () -> Unit,
  onReloadClick: () -> Unit,
  onToggleWideMode: () -> Unit,
  onOpenLastExport: () -> Unit,
) {
  Surface(
    color = Color.White,
    tonalElevation = 3.dp,
    shadowElevation = 6.dp,
    modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
  ) {
    Column {
      HorizontalDivider(color = Color(0xFFE2E8F0), thickness = 1.dp)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        BottomBarAction(
          icon = Icons.AutoMirrored.Filled.ArrowBack,
          label = stringResource(R.string.action_back),
          tint = NavyPrimary,
          testTag = "bottom_back_button",
          onClick = onBackClick,
        )
        BottomBarAction(
          icon = Icons.Filled.Refresh,
          label = stringResource(R.string.action_reload),
          tint = BlueAccent,
          testTag = "bottom_reload_button",
          onClick = onReloadClick,
        )
        BottomBarAction(
          icon = if (isWideMode) Icons.Filled.PhoneAndroid else Icons.Filled.TableView,
          label =
            if (isWideMode) stringResource(R.string.action_mobile_view)
            else stringResource(R.string.action_wide_view),
          tint = if (isWideMode) AmberSecondary else Color(0xFF334155),
          isHighlighted = isWideMode,
          testTag = "bottom_viewport_toggle_button",
          onClick = onToggleWideMode,
        )
        BottomBarAction(
          icon = Icons.Filled.Description,
          label = "Tệp Excel",
          tint = if (hasExportedFile) EmeraldSuccess else Color(0xFF94A3B8),
          enabled = hasExportedFile,
          isHighlighted = hasExportedFile,
          testTag = "bottom_excel_button",
          onClick = onOpenLastExport,
        )
      }
    }
  }
}

@Composable
private fun BottomBarAction(
  icon: ImageVector,
  label: String,
  tint: Color,
  testTag: String,
  enabled: Boolean = true,
  isHighlighted: Boolean = false,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(12.dp),
    color = if (isHighlighted) tint.copy(alpha = 0.12f) else Color.Transparent,
    modifier = Modifier.height(48.dp).testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = tint,
        modifier = Modifier.size(20.dp),
      )
      Spacer(modifier = Modifier.width(5.dp))
      Text(
        text = label,
        color = tint,
        fontSize = 12.sp,
        fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.SemiBold,
        maxLines = 1,
      )
    }
  }
}
