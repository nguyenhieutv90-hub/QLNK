package com.example.web

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

class AndroidWebBridge(
  private val context: Context,
  private val onSaveExcelBase64: (base64Data: String, fileName: String, mimeType: String?) -> Unit,
  private val onClipboardCopied: (message: String) -> Unit,
) {
  private val mainHandler = Handler(Looper.getMainLooper())

  @JavascriptInterface
  fun saveBase64File(base64Data: String, fileName: String, mimeType: String?) {
    mainHandler.post { onSaveExcelBase64(base64Data, fileName, mimeType) }
  }

  @JavascriptInterface
  fun copyToClipboard(text: String) {
    mainHandler.post {
      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      clipboard?.setPrimaryClip(ClipData.newPlainText("AppsScript", text))
      onClipboardCopied("Đã sao chép mã Google Apps Script vào bộ nhớ tạm!")
    }
  }
}

object WebBridgeHelper {

  fun buildInjectedBootstrapJs(isWideMode: Boolean): String =
    """
    (function() {
      try {
        // 1. Mobile CSS optimization for narrow screens
        if (!document.getElementById('android-mobile-polish')) {
          var style = document.createElement('style');
          style.id = 'android-mobile-polish';
          style.textContent = [
            '@media (max-width: 900px) {',
            '  .sticky.top-0.z-30 { position: relative !important; top: auto !important; }',
            '}',
            '.custom-scrollbar { -webkit-overflow-scrolling: touch; }',
            'button, a, select, input { touch-action: manipulation; }'
          ].join('\n');
          document.head.appendChild(style);
        }

        // 2. Viewport switcher between Mobile and Wide Table mode
        window.__setAndroidWideMode = function(wide) {
          var meta = document.querySelector('meta[name="viewport"]');
          if (!meta) {
            meta = document.createElement('meta');
            meta.name = 'viewport';
            document.head.appendChild(meta);
          }
          if (wide) {
            meta.setAttribute('content', 'width=1280, initial-scale=0.35, minimum-scale=0.25, maximum-scale=3.0, user-scalable=yes');
          } else {
            meta.setAttribute('content', 'width=device-width, initial-scale=1.0, minimum-scale=0.5, maximum-scale=3.0, user-scalable=yes');
          }
        };
        window.__setAndroidWideMode(${if (isWideMode) "true" else "false"});

        // 3. Hook SheetJS XLSX.writeFile to bridge downloads natively to Android
        function hookXlsx() {
          if (window.XLSX && !window.XLSX.__androidHooked) {
            var origWriteFile = window.XLSX.writeFile;
            window.XLSX.writeFile = function(wb, filename, opts) {
              try {
                if (window.AndroidBridge && typeof window.AndroidBridge.saveBase64File === 'function') {
                  var b64 = window.XLSX.write(wb, { bookType: 'xlsx', type: 'base64' });
                  window.AndroidBridge.saveBase64File(
                    b64,
                    filename || 'Bao_Cao_Ho_Dan.xlsx',
                    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
                  );
                  return;
                }
              } catch (err) {
                console.warn('Android XLSX bridge fallback:', err);
              }
              return origWriteFile.apply(this, arguments);
            };
            window.XLSX.__androidHooked = true;
          }
        }
        hookXlsx();
        var hookRetry = 0;
        var hookTimer = setInterval(function() {
          hookXlsx();
          hookRetry++;
          if ((window.XLSX && window.XLSX.__androidHooked) || hookRetry > 20) {
            clearInterval(hookTimer);
          }
        }, 500);

        // 4. Native Clipboard bridge for copying Apps Script snippet
        if (typeof window.copyAppsScriptSnippet === 'function' && !window.__copyHooked) {
          window.copyAppsScriptSnippet = function() {
            var codeText = document.getElementById('appsScriptSnippet')?.textContent || '';
            if (window.AndroidBridge && typeof window.AndroidBridge.copyToClipboard === 'function') {
              window.AndroidBridge.copyToClipboard(codeText);
              if (typeof window.showToast === 'function') {
                window.showToast('Đã sao chép mã Google Apps Script vào bộ nhớ tạm!', 'success');
              }
            }
          };
          window.__copyHooked = true;
        }

        // 5. Polyfill optional Apps Script helper functions referenced by the HTML modal
        if (typeof window.fetchRowsFromAppsScriptRead_ !== 'function') {
          window.fetchRowsFromAppsScriptRead_ = function(webhookUrl, sheetName) {
            return new Promise(function(resolve) {
              if (!webhookUrl) { resolve(null); return; }
              var cb = '__gs_read_' + Date.now() + '_' + Math.floor(Math.random() * 10000);
              var s = document.createElement('script');
              var done = false;
              var cleanup = function() {
                if (s.parentNode) s.parentNode.removeChild(s);
                try { delete window[cb]; } catch(e) { window[cb] = undefined; }
              };
              var t = setTimeout(function() {
                if (done) return;
                done = true; cleanup(); resolve(null);
              }, 10000);
              window[cb] = function(res) {
                if (done) return;
                done = true; clearTimeout(t); cleanup();
                resolve(res && res.status === 'ok' && Array.isArray(res.rows) ? res.rows : null);
              };
              var sep = webhookUrl.indexOf('?') === -1 ? '?' : '&';
              var params = new URLSearchParams();
              params.set('callback', cb);
              if (sheetName) params.set('sheetName', sheetName);
              params.set('_ts', String(Date.now()));
              s.src = webhookUrl + sep + params.toString();
              s.onerror = function() { if (!done) { done = true; clearTimeout(t); cleanup(); resolve(null); } };
              document.body.appendChild(s);
            });
          };
        }

        if (typeof window.pushCurrentDataToGoogleSheet !== 'function') {
          window.pushCurrentDataToGoogleSheet = async function(isSilent, showFeedback) {
            var webhookUrl = typeof window.getResolvedAppsScriptWebhookUrl === 'function'
              ? window.getResolvedAppsScriptWebhookUrl() : '';
            if (!webhookUrl) {
              if (showFeedback && typeof window.showToast === 'function') {
                window.showToast('Chưa cấu hình link Apps Script (/exec)!', 'warning');
              }
              return false;
            }
            var rows = typeof window.buildExportRowsMatrix === 'function' ? window.buildExportRowsMatrix() : [];
            var ok = await window.sendWebhookPayload(webhookUrl, {
              action: 'sync_all',
              sheetName: typeof window.getSetting === 'function' ? window.getSetting('gsheet_name', '') : '',
              allowReplaceAll: true,
              rows: rows
            });
            if (showFeedback && typeof window.showToast === 'function') {
              window.showToast(ok ? 'Đã đẩy toàn bộ dữ liệu lên Google Sheet!' : 'Không thể đẩy dữ liệu lên Google Sheet!', ok ? 'success' : 'error');
            }
            return ok;
          };
        }

        if (typeof window.testAppsScriptWriteConnection !== 'function') {
          window.testAppsScriptWriteConnection = async function() {
            var webhookUrl = typeof window.getResolvedAppsScriptWebhookUrl === 'function'
              ? window.getResolvedAppsScriptWebhookUrl() : '';
            if (!webhookUrl) {
              if (typeof window.showToast === 'function') window.showToast('Vui lòng nhập link Apps Script (/exec)!', 'warning');
              return;
            }
            var res = await window.sendWebhookJsonpGet_(webhookUrl, { action: 'ping' });
            if (typeof window.showToast === 'function') {
              window.showToast(
                res && res.ok ? 'Kết nối ghi Google Apps Script (/exec) thành công!' : ('Kiểm tra ghi thất bại: ' + (res && res.message || 'Lỗi mạng')),
                res && res.ok ? 'success' : 'error'
              );
            }
          };
        }

        // 6. Android Back Button handler inside SPA modals / popovers / inline editor
        window.__handleAndroidBack = function() {
          var modalClosers = [
            ['confirmDialogModal', 'closeConfirmDialog'],
            ['googleSheetModal', 'closeGoogleSheetModal'],
            ['excelImportModal', 'closeExcelImportModal'],
            ['addHouseholdModal', 'closeAddHouseholdModal'],
            ['configModal', 'closeConfigModal'],
            ['accountModal', 'closeAccountModal']
          ];
          for (var i = 0; i < modalClosers.length; i++) {
            var el = document.getElementById(modalClosers[i][0]);
            if (el && !el.classList.contains('hidden')) {
              var fn = window[modalClosers[i][1]];
              if (typeof fn === 'function') fn();
              return true;
            }
          }
          var p1 = document.getElementById('memberQuickDetailPopover');
          var p2 = document.getElementById('allTabMemberQuickDetailPopover');
          if ((p1 && !p1.classList.contains('hidden')) || (p2 && !p2.classList.contains('hidden'))) {
            if (typeof window.closeMemberQuickPopover === 'function') window.closeMemberQuickPopover();
            return true;
          }
          if (typeof editingMemberId !== 'undefined' && editingMemberId) {
            if (typeof window.cancelInlineMemberEdit === 'function') window.cancelInlineMemberEdit('HOUSEHOLD');
            return true;
          }
          if (typeof editingAllTabMemberId !== 'undefined' && editingAllTabMemberId) {
            if (typeof window.cancelInlineMemberEdit === 'function') window.cancelInlineMemberEdit('ALL');
            return true;
          }
          return false;
        };
      } catch (e) {
        console.error('Android bootstrap injection error:', e);
      }
    })();
    """.trimIndent()
}
