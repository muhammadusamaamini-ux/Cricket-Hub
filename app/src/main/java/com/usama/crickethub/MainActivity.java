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

    private void reply(String id, int code, String body) {
        final String js = "window.__http&&__http(" + org.json.JSONObject.quote(id) + "," + code + ","
                + org.json.JSONObject.quote(body) + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    private class Bridge {
        @JavascriptInterface
        public String version() { return "build " + Updater.installedBuild(MainActivity.this); }

        @JavascriptInterface
        public void checkUpdates() { runOnUiThread(() -> Updater.check(MainActivity.this)); }

        /** Reads cricket data (your CricketData.org key) and the daily lists from your GitHub. */
        @JavascriptInterface
        public void httpGet(String url, String id) {
            if (url == null || !(url.startsWith("https://api.cricapi.com/") || url.startsWith("https://raw.githubusercontent.com/muhammadusamaamini-ux/"))) {
                reply(id, 0, "");
                return;
            }
            new Thread(() -> {
                int code = 0;
                String body = "";
                try {
                    java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    con.setConnectTimeout(15000);
                    con.setReadTimeout(30000);
                    con.setRequestProperty("User-Agent", "CricketHub-Android");
                    code = con.getResponseCode();
                    java.io.InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream();
                    if (in != null) {
                        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        in.close();
                        body = out.toString("UTF-8");
                    }
                } catch (Exception ignored) { }
                reply(id, code, body);
            }).start();
        }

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
