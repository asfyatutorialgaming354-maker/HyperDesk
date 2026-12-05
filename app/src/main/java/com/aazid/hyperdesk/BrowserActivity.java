package com.aazid.hyperdesk;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import android.app.Activity;

/**
 * Browser WebView native penuh — tidak kena X-Frame-Options / CSP frame-ancestors.
 * Dipanggil dari HTML: AndroidBridge.openInAppBrowser(url)
 */
public class BrowserActivity extends Activity {
    public static final String EXTRA_URL = "url";

    private WebView web;
    private EditText urlBar;
    private ProgressBar progress;
    private TextView titleView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().setFlags(
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        } catch (Exception ignored) {}

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0b1220"));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(Color.parseColor("#111827"));
        int pad = dp(6);
        bar.setPadding(pad, pad, pad, pad);

        bar.addView(textBtn("←", v -> {
            if (web != null && web.canGoBack()) web.goBack();
            else finish();
        }));
        bar.addView(textBtn("✕", v -> finish()));

        urlBar = new EditText(this);
        urlBar.setHint("https://");
        urlBar.setSingleLine(true);
        urlBar.setTextColor(Color.WHITE);
        urlBar.setHintTextColor(Color.parseColor("#94a3b8"));
        urlBar.setBackgroundColor(Color.parseColor("#1e293b"));
        urlBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        urlBar.setTextSize(13f);
        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        urlLp.setMargins(dp(4), 0, dp(4), 0);
        urlBar.setLayoutParams(urlLp);
        urlBar.setOnEditorActionListener((tv, actionId, event) -> {
            go(urlBar.getText().toString());
            return true;
        });
        bar.addView(urlBar);

        bar.addView(textBtn("↻", v -> { if (web != null) web.reload(); }));
        bar.addView(textBtn("↗", v -> openExternal()));
        bar.addView(textBtn("Go", v -> go(urlBar.getText().toString())));
        root.addView(bar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        root.addView(progress);

        titleView = new TextView(this);
        titleView.setTextColor(Color.parseColor("#94a3b8"));
        titleView.setTextSize(11f);
        titleView.setPadding(dp(12), dp(4), dp(12), dp(4));
        titleView.setText("HyperDesk Browser");
        root.addView(titleView);

        web = new WebView(this);
        web.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        web.setBackgroundColor(Color.WHITE);
        root.addView(web);
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try { s.setSafeBrowsingEnabled(false); } catch (Exception ignored) {}
        }
        // Hapus penanda WebView "; wv" agar Google/dll tidak langsung reCAPTCHA
        try {
            String ua = s.getUserAgentString();
            if (ua == null) ua = "";
            ua = ua.replace("; wv", "").replace(" Version/4.0", "");
            // Pastikan terlihat seperti Chrome mobile biasa
            if (!ua.contains("Chrome/")) {
                ua = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
            }
            s.setUserAgentString(ua);
        } catch (Exception ignored) {}

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {}

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (u == null) return false;
                String scheme = u.getScheme();
                if (scheme == null) return false;
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)
                        || "about".equalsIgnoreCase(scheme) || "data".equalsIgnoreCase(scheme)
                        || "blob".equalsIgnoreCase(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (url != null) urlBar.setText(url);
                progress.setVisibility(View.VISIBLE);
                progress.setProgress(8);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null) urlBar.setText(url);
                progress.setProgress(100);
                progress.setVisibility(View.GONE);
                String t = view.getTitle();
                if (t != null && !t.isEmpty()) titleView.setText(t);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null) titleView.setText(title);
            }
        });

        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    Toast.makeText(BrowserActivity.this, "Unduhan dialihkan ke browser sistem", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(BrowserActivity.this, "Unduhan gagal", Toast.LENGTH_SHORT).show();
                }
            }
        });

        String start = getIntent() != null ? getIntent().getStringExtra(EXTRA_URL) : null;
        if (start == null || start.trim().isEmpty()) start = "https://www.google.com";
        go(start);
    }

    private void openExternal() {
        try {
            String u = web != null ? web.getUrl() : null;
            if (u == null || u.isEmpty()) u = urlBar.getText().toString().trim();
            if (u.isEmpty()) return;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Tidak bisa buka browser sistem", Toast.LENGTH_SHORT).show();
        }
    }

    private void go(String raw) {
        if (raw == null) return;
        String u = raw.trim();
        if (u.isEmpty()) return;
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            if (u.contains(".") && !u.contains(" ")) u = "https://" + u;
            else u = "https://www.google.com/search?q=" + Uri.encode(u);
        }
        // igu=1 = mode embed Google → sering kena captcha di WebView
        u = u.replace("igu=1&", "").replace("&igu=1", "").replace("?igu=1", "");
        if (u.contains("google.") && u.contains("/search") && !u.contains("q=")) {
            u = "https://www.google.com/";
        }
        urlBar.setText(u);
        web.loadUrl(u);
    }

    private Button textBtn(String label, View.OnClickListener click) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(label);
        b.setTextColor(Color.parseColor("#e2e8f0"));
        b.setTextSize(13f);
        b.setMinWidth(dp(42));
        b.setMinimumWidth(dp(42));
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        b.setOnClickListener(click);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.stopLoading();
                web.loadUrl("about:blank");
                ((ViewGroup) web.getParent()).removeView(web);
                web.destroy();
            }
        } catch (Exception ignored) {}
        super.onDestroy();
    }
            }
