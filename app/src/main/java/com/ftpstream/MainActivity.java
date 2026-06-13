package com.ftpstream;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

/**
 * MainActivity - the main screen.
 * Contains a built-in browser (WebView) and intercepts download links.
 * When a download is detected, it asks the user to confirm uploading to FTP.
 */
public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private EditText urlBar;
    private ProgressBar pageLoadProgress;
    private ProgressBar transferProgress;
    private TextView transferStatus;
    private View transferPanel;

    private FtpUploadService uploadService;
    private boolean serviceBound = false;

    // --- Service connection ---

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            FtpUploadService.LocalBinder binder = (FtpUploadService.LocalBinder) service;
            uploadService = binder.getService();
            serviceBound = true;

            // Listen for progress updates
            uploadService.setProgressListener(new FtpUploadService.ProgressListener() {
                @Override
                public void onProgress(TransferRecord record) {
                    runOnUiThread(() -> updateTransferPanel(record));
                }

                @Override
                public void onComplete(TransferRecord record) {
                    runOnUiThread(() -> {
                        updateTransferPanel(record);
                        Toast.makeText(MainActivity.this,
                            "✓ Uploaded: " + record.fileName, Toast.LENGTH_LONG).show();
                    });
                }

                @Override
                public void onError(TransferRecord record, String error) {
                    runOnUiThread(() -> {
                        transferPanel.setVisibility(View.GONE);
                        Toast.makeText(MainActivity.this,
                            "✗ Failed: " + error, Toast.LENGTH_LONG).show();
                    });
                }
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
        }
    };

    // --- Lifecycle ---

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        setupToolbar();
        setupViews();
        setupWebView();
        startAndBindService();
        checkFtpConfigured();
        requestNotificationPermission();
    }

    private void setupToolbar() {
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }
    }

    private void setupViews() {
        webView         = findViewById(R.id.webview);
        urlBar          = findViewById(R.id.url_bar);
        pageLoadProgress = findViewById(R.id.page_load_progress);
        transferProgress = findViewById(R.id.transfer_progress);
        transferStatus   = findViewById(R.id.transfer_status);
        transferPanel    = findViewById(R.id.transfer_panel);

        transferPanel.setVisibility(View.GONE);

        // URL bar: navigate when user presses Enter
        urlBar.setOnEditorActionListener((v, actionId, event) -> {
            navigateTo(urlBar.getText().toString());
            return true;
        });

        // Back / Forward buttons
        ImageButton btnBack    = findViewById(R.id.btn_back);
        ImageButton btnForward = findViewById(R.id.btn_forward);
        ImageButton btnRefresh = findViewById(R.id.btn_refresh);

        btnBack.setOnClickListener(v -> { if (webView.canGoBack()) webView.goBack(); });
        btnForward.setOnClickListener(v -> { if (webView.canGoForward()) webView.goForward(); });
        btnRefresh.setOnClickListener(v -> webView.reload());
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        // Set a real browser user-agent so sites don't block us
        settings.setUserAgentString(
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        );

        // Track page loading progress in the URL bar area
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                pageLoadProgress.setProgress(newProgress);
                pageLoadProgress.setVisibility(newProgress < 100 ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                // Could update title bar here if desired
            }
        });

        // Update URL bar as user navigates
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                urlBar.setText(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                // Let the WebView handle normal http/https links
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    return false;
                }
                // For other schemes (intent://, blob://, etc.) let the system handle
                return true;
            }
        });

        // *** THIS IS THE KEY PART ***
        // DownloadListener fires whenever the browser would normally download a file
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            // Extract a clean filename
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            showDownloadConfirmDialog(url, fileName, contentLength);
        });

        // Start on Google (user can navigate from here)
        webView.loadUrl("https://www.google.com");
    }

    private void startAndBindService() {
        Intent serviceIntent = new Intent(this, FtpUploadService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    // --- Download intercept dialog ---

    /**
     * Shows a bottom sheet asking the user to confirm FTP upload.
     * This appears the moment a download link is clicked.
     */
    private void showDownloadConfirmDialog(String url, String fileName, long fileSize) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_download_confirm, null);
        dialog.setContentView(view);

        TextView tvFileName  = view.findViewById(R.id.tv_file_name);
        TextView tvFileSize  = view.findViewById(R.id.tv_file_size);
        TextView tvFtpServer = view.findViewById(R.id.tv_ftp_server);
        EditText etFileName  = view.findViewById(R.id.et_file_name);
        MaterialButton btnUpload = view.findViewById(R.id.btn_upload_ftp);
        MaterialButton btnCancel = view.findViewById(R.id.btn_cancel);

        tvFileName.setText(fileName);
        etFileName.setText(fileName);

        if (fileSize > 0) {
            tvFileSize.setText(formatBytes(fileSize));
        } else {
            tvFileSize.setText("Size unknown");
        }

        FtpConfig config = new FtpConfig(this);
        if (config.isConfigured()) {
            tvFtpServer.setText("→ " + config.getSummary());
        } else {
            tvFtpServer.setText("⚠ FTP not configured — go to Settings first");
            btnUpload.setEnabled(false);
        }

        btnUpload.setOnClickListener(v -> {
            String customName = etFileName.getText().toString().trim();
            if (customName.isEmpty()) customName = fileName;

            if (!serviceBound) {
                Toast.makeText(this, "Service not ready, please wait", Toast.LENGTH_SHORT).show();
                return;
            }

            uploadService.queueTransfer(url, customName);
            dialog.dismiss();
            Toast.makeText(this, "Transfer started: " + customName, Toast.LENGTH_SHORT).show();
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    // --- Transfer progress panel ---

    private void updateTransferPanel(TransferRecord record) {
        transferPanel.setVisibility(View.VISIBLE);

        String statusText;
        switch (record.status) {
            case DOWNLOADING:
                statusText = "⬇ Downloading: " + record.fileName;
                break;
            case UPLOADING:
                statusText = "⬆ Uploading to FTP: " + record.fileName
                    + "\n" + record.getProgressText();
                break;
            case DONE:
                statusText = "✓ Done: " + record.fileName;
                break;
            case FAILED:
                statusText = "✗ Failed: " + record.errorMsg;
                break;
            default:
                statusText = "Queued: " + record.fileName;
        }

        transferStatus.setText(statusText);

        int pct = record.getProgressPercent();
        if (pct >= 0) {
            transferProgress.setIndeterminate(false);
            transferProgress.setProgress(pct);
        } else {
            transferProgress.setIndeterminate(true);
        }

        if (record.status == TransferRecord.Status.DONE ||
            record.status == TransferRecord.Status.FAILED) {
            transferPanel.postDelayed(() -> transferPanel.setVisibility(View.GONE), 4000);
        }
    }

    // --- Navigation ---

    private void navigateTo(String input) {
        String url = input.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            // If it looks like a URL, add https
            if (url.contains(".") && !url.contains(" ")) {
                url = "https://" + url;
            } else {
                // Treat as a Google search
                url = "https://www.google.com/search?q=" + Uri.encode(url);
            }
        }
        webView.loadUrl(url);
        urlBar.setText(url);
    }

    // --- FTP config check ---

    private void checkFtpConfigured() {
        FtpConfig config = new FtpConfig(this);
        if (!config.isConfigured()) {
            new AlertDialog.Builder(this)
                .setTitle("Set up FTP Server")
                .setMessage("You haven't configured your FTP server yet.\n\nGo to Settings to enter your FTP details.")
                .setPositiveButton("Open Settings", (d, w) ->
                    startActivity(new Intent(this, SettingsActivity.class)))
                .setNegativeButton("Later", null)
                .show();
        }
    }

    // --- Permission ---

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.requestPermissions(this,
                new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 100);
        }
    }

    // --- Menu ---

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        } else if (id == R.id.menu_history) {
            startActivity(new Intent(this, HistoryActivity.class));
            return true;
        } else if (id == R.id.menu_home) {
            webView.loadUrl("https://www.google.com");
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // --- Back button navigates WebView ---

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    // --- Cleanup ---

    @Override
    protected void onDestroy() {
        if (serviceBound) {
            unbindService(serviceConnection);
            serviceBound = false;
        }
        super.onDestroy();
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024)               return bytes + " B";
        if (bytes < 1024 * 1024)        return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
