package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.util.ExcelFileManager
import com.example.util.ExportedExcelResult
import com.example.util.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JsDialogRequest(
  val title: String,
  val message: String,
  val isConfirm: Boolean,
  val onConfirm: () -> Unit,
  val onCancel: () -> Unit,
)

data class MainUiState(
  val loadProgress: Int = 0,
  val isPageLoaded: Boolean = false,
  val isWideMode: Boolean = false,
  val lastExportedExcel: ExportedExcelResult? = null,
  val showExportDialog: Boolean = false,
  val pendingLegacySaveBytes: ByteArray? = null,
  val pendingLegacyFileName: String? = null,
  val statusMessage: String? = null,
  val jsDialog: JsDialogRequest? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

  private val networkMonitor = NetworkMonitor(application)

  val isOnline: StateFlow<Boolean> =
    networkMonitor.observeIsOnline()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

  private val _uiState = MutableStateFlow(MainUiState())
  val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

  fun onProgressChanged(progress: Int) {
    _uiState.update { it.copy(loadProgress = progress) }
  }

  fun onPageFinished() {
    _uiState.update { it.copy(isPageLoaded = true, loadProgress = 100) }
  }

  fun toggleWideMode(): Boolean {
    val next = !_uiState.value.isWideMode
    _uiState.update { it.copy(isWideMode = next) }
    return next
  }

  fun handleExcelBase64Export(base64Data: String, fileName: String, mimeType: String?) {
    viewModelScope.launch {
      val result =
        ExcelFileManager.saveBase64Excel(
          context = getApplication(),
          base64OrDataUrl = base64Data,
          rawFileName = fileName,
          mimeType = mimeType,
        )
      result
        .onSuccess { exported ->
          _uiState.update {
            it.copy(
              lastExportedExcel = exported,
              showExportDialog = true,
              pendingLegacySaveBytes = exported.rawBytes,
              pendingLegacyFileName = if (!exported.savedToDownloads) exported.fileName else null,
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(statusMessage = "Lỗi xuất Excel: ${err.localizedMessage ?: "Không rõ"}")
          }
        }
    }
  }

  fun clearLegacyPendingSave() {
    _uiState.update { it.copy(pendingLegacySaveBytes = null, pendingLegacyFileName = null) }
  }

  fun showExportDialog() {
    if (_uiState.value.lastExportedExcel != null) {
      _uiState.update { it.copy(showExportDialog = true) }
    }
  }

  fun dismissExportDialog() {
    _uiState.update { it.copy(showExportDialog = false) }
  }

  fun showStatusMessage(message: String) {
    _uiState.update { it.copy(statusMessage = message) }
  }

  fun consumeStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }

  fun showJsDialog(request: JsDialogRequest) {
    _uiState.update { it.copy(jsDialog = request) }
  }

  fun dismissJsDialog() {
    _uiState.update { it.copy(jsDialog = null) }
  }
}
