package com.usama.crickethub;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;

/**
 * Cricket Hub: the page inside the APK shows the matches (read from your GitHub)
 * and this class opens the official apps/websites, sets match reminders and checks for updates.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + HOST + "/assets/index.html";
    private static final int REQ_NOTIFY = 5;

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setTextZoom(100);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (HOST.equals(request.getUrl().getHost())) return loader.shouldInterceptRequest(request.getUrl());
                return null; // the match list from GitHub
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (HOST.equals(request.getUrl().getHost())) return false;
                openLink(request.getUrl().toString());
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "CricketAndroid");
        web.loadUrl(HOME);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            SharedPreferences sp = getSharedPreferences("app", MODE_PRIVATE);
            if (!sp.getBoolean("askedNotify", false)) {
                sp.edit().putBoolean("askedNotify", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
            }
        }

        Updater.schedule(this);
        handle(getIntent(), true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent, false);
    }

    private void handle(Intent intent, boolean starting) {
        if (intent != null && intent.getBooleanExtra("update", false)) {
            Updater.check(this);
            return;
        }
        String match = intent == null ? null : intent.getStringExtra("match");
        if (match != null && web != null) {
            String js = "window.openMatch&&openMatch(" + org.json.JSONObject.quote(match) + ")";
            if (starting) web.postDelayed(() -> web.evaluateJavascript(js, null), 1500);
            else web.evaluateJavascript(js, null);
        }
        if (starting) {
            final Context app = getApplicationContext();
            new Thread(() -> {
                try { Updater.checkAndNotify(app); } catch (Exception ignored) { }
            }).start();
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack?goBack():false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    /** Opens the official app if it's installed (Tamasha, Myco, YouTube…), otherwise the browser. */
    private void openLink(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app or browser can open this link.", Toast.LENGTH_LONG).show();
        }
    }

    private class Bridge {
        @JavascriptInterface
        public String version() { return "build " + Updater.installedBuild(MainActivity.this); }

        @JavascriptInterface
        public void checkUpdates() { runOnUiThread(() -> Updater.check(MainActivity.this)); }

        @JavascriptInterface
        public void open(String url) {
            if (url != null && url.startsWith("https://")) runOnUiThread(() -> openLink(url));
        }

        /** [{id, title, text, at(ms)}] for the matches you follow. */
        @JavascriptInterface
        public void setAlerts(String json) { AlertReceiver.save(MainActivity.this, json); }

        @JavascriptInterface
        public boolean canNotify() {
            return Build.VERSION.SDK_INT < 33
                    || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface
        public void askNotify() {
            if (Build.VERSION.SDK_INT >= 33) runOnUiThread(() ->
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY));
        }
    }
}
