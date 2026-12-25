package com.stickerpocket.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private Uri pendingCameraPhotoUri;
    private String pendingBackupJsonContent;

    private final ExecutorService networkExecutor = Executors.newCachedThreadPool();

    // Gallery / File Chooser Result Launcher
    private final ActivityResultLauncher<Intent> fileChooserLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (filePathCallback == null) return;
            Uri[] results = null;

            if (result.getResultCode() == Activity.RESULT_OK) {
                Intent data = result.getData();
                if (data != null && (data.getData() != null || data.getClipData() != null)) {
                    if (data.getClipData() != null) {
                        ClipData clipData = data.getClipData();
                        List<Uri> uris = new ArrayList<>();
                        for (int i = 0; i < clipData.getItemCount(); i++) {
                            Uri u = clipData.getItemAt(i).getUri();
                            if (u != null) uris.add(u);
                        }
                        results = uris.toArray(new Uri[0]);
                    } else if (data.getData() != null) {
                        results = new Uri[]{data.getData()};
                    }
                } else if (pendingCameraPhotoUri != null) {
                    results = new Uri[]{pendingCameraPhotoUri};
                }
            }

            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            pendingCameraPhotoUri = null;
        });

    // Camera Permission Launcher for direct photo capture on OPPO Reno 12
    private final ActivityResultLauncher<String> cameraPermissionLauncher =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
            if (isGranted) {
                launchCameraCaptureIntent();
            } else {
                Toast.makeText(this, "未授予相机权限，已切换为从相册选图", Toast.LENGTH_SHORT).show();
                launchGalleryPickerIntent("image/*", true);
            }
        });

    // Native SAF Save Backup File Launcher
    private final ActivityResultLauncher<String> saveDocumentLauncher =
        registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
            if (uri != null && pendingBackupJsonContent != null) {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os != null) {
                        os.write(pendingBackupJsonContent.getBytes(StandardCharsets.UTF_8));
                        os.flush();
                        Toast.makeText(this, "备份已保存到手机文件管理！", Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(this, "保存备份失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
            pendingBackupJsonContent = null;
        });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        final WebViewAssetLoader assetLoader = new WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
            .build();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                WebView webView,
                ValueCallback<Uri[]> filePathCallback,
                FileChooserParams fileChooserParams
            ) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;

                boolean capture = fileChooserParams.isCaptureEnabled();
                String[] acceptTypes = fileChooserParams.getAcceptTypes();
                String mime = "image/*";
                if (acceptTypes != null && acceptTypes.length > 0 && acceptTypes[0] != null && !acceptTypes[0].isEmpty()) {
                    if (acceptTypes[0].contains("json")) {
                        mime = "application/json";
                    }
                }
                boolean allowMultiple = fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;

                if (capture && "image/*".equals(mime)) {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                        launchCameraCaptureIntent();
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
                    }
                } else {
                    launchGalleryPickerIntent(mime, allowMultiple);
                }
                return true;
            }
        });

        // OPPO Reno 12 ColorOS gesture back support
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){ return !!(window.__handleAndroidBack && window.__handleAndroidBack()); })()",
                    result -> {
                        if (!"true".equals(result)) {
                            setEnabled(false);
                            getOnBackPressedDispatcher().onBackPressed();
                            setEnabled(true);
                        }
                    }
                );
            }
        });

        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    private void launchCameraCaptureIntent() {
        try {
            File dir = new File(getCacheDir(), "camera_photos");
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File photoFile = File.createTempFile("stk_" + System.currentTimeMillis(), ".jpg", dir);
            pendingCameraPhotoUri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".fileprovider",
                photoFile
            );
            Intent captureIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            captureIntent.putExtra(MediaStore.EXTRA_OUTPUT, pendingCameraPhotoUri);
            captureIntent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            fileChooserLauncher.launch(captureIntent);
        } catch (IOException e) {
            pendingCameraPhotoUri = null;
            launchGalleryPickerIntent("image/*", false);
        }
    }

    private void launchGalleryPickerIntent(String mimeType, boolean multiple) {
        pendingCameraPhotoUri = null;
        Intent pickIntent = new Intent(Intent.ACTION_GET_CONTENT);
        pickIntent.addCategory(Intent.CATEGORY_OPENABLE);
        pickIntent.setType(mimeType);
        if (multiple) {
            pickIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        fileChooserLauncher.launch(Intent.createChooser(pickIntent, "选择文件或订单截图"));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        networkExecutor.shutdownNow();
    }

    public class AndroidBridge {

        @JavascriptInterface
        public void saveJsonBackup(String filename, String jsonContent) {
            runOnUiThread(() -> {
                pendingBackupJsonContent = jsonContent;
                saveDocumentLauncher.launch(filename);
            });
        }

        /**
         * Native CORS-free HTTPS POST bridge for Douyin Mall screenshot AI Vision APIs
         * (Zhipu GLM-4V, Doubao Vision, Qwen-VL, SiliconFlow, Google Gemini Interactions).
         */
        @JavascriptInterface
        public void postJsonAsync(String reqId, String urlStr, String headersJson, String bodyStr) {
            networkExecutor.execute(() -> {
                int statusCode = 0;
                String responseBody = "";
                String errorMsg = null;
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(25000);
                    conn.setReadTimeout(75000);
                    conn.setDoInput(true);
                    conn.setDoOutput(true);

                    if (headersJson != null && !headersJson.isEmpty()) {
                        JSONObject headers = new JSONObject(headersJson);
                        Iterator<String> keys = headers.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            conn.setRequestProperty(k, headers.optString(k));
                        }
                    }

                    byte[] payloadBytes = bodyStr.getBytes(StandardCharsets.UTF_8);
                    conn.setFixedLengthStreamingMode(payloadBytes.length);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(payloadBytes);
                        os.flush();
                    }

                    statusCode = conn.getResponseCode();
                    InputStream is = (statusCode >= 200 && statusCode < 400)
                        ? conn.getInputStream()
                        : conn.getErrorStream();

                    if (is != null) {
                        StringBuilder sb = new StringBuilder();
                        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                sb.append(line).append('\n');
                            }
                        }
                        responseBody = sb.toString();
                    }
                } catch (Exception e) {
                    errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }

                final int finalStatus = statusCode;
                final String finalBody = responseBody;
                final String finalErr = errorMsg;

                runOnUiThread(() -> {
                    String js = "window.__onNativeHttpResponse && window.__onNativeHttpResponse("
                        + JSONObject.quote(reqId) + ","
                        + finalStatus + ","
                        + JSONObject.quote(finalBody) + ","
                        + (finalErr == null ? "null" : JSONObject.quote(finalErr))
                        + ");";
                    webView.evaluateJavascript(js, null);
                });
            });
        }
    }
}
