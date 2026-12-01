package com.aazid.hyperdesk;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.graphics.Color;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public class MainActivity extends Activity {
    private WebView webView;
    private static WebView activeWebView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hideSystemUI();

        webView = new WebView(this);
        activeWebView = webView;
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.setSafeBrowsingEnabled(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }
        // Desktop Edge User-Agent sesuai konstanta HD_EDGE_UA di index.html
        // Mode desktop: User-Agent Edge desktop (wajib untuk builder + WebView)
        s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0");

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    private void hideSystemUI() {
        Window window = getWindow();
        // Fullscreen edge-to-edge termasuk area lubang kamera / notch
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
        }
        window.getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
        );
        // WebView ikut full
        if (webView != null) {
            webView.setPadding(0, 0, 0, 0);
            webView.setBackgroundColor(Color.BLACK);
        }
    }

    public static void pushNotifToWeb(final String jsonArrayStr) {
        if (activeWebView != null) {
            activeWebView.post(new Runnable() {
                @Override
                public void run() {
                    String safe = jsonArrayStr.replace("\\", "\\\\").replace("'", "\\'");
                    activeWebView.evaluateJavascript(
                        "if(window.renderHyperDeskNotifs){window.renderHyperDeskNotifs(JSON.parse('" + safe + "'));}" +
                        "if(window.onAndroidNotification){window.onAndroidNotification(JSON.parse('" + safe + "'));}",
                        null
                    );
                }
            });
        }
    }

    private String drawableToBase64(Drawable drawable) {
        try {
            int size = 96;
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            if (drawable instanceof BitmapDrawable && ((BitmapDrawable) drawable).getBitmap() != null) {
                Bitmap src = ((BitmapDrawable) drawable).getBitmap();
                Bitmap scaled = Bitmap.createScaledBitmap(src, size, size, true);
                canvas.drawBitmap(scaled, 0, 0, null);
            } else {
                drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
                drawable.draw(canvas);
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, baos);
            return "data:image/png;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    public class AndroidBridge {
        @JavascriptInterface
        public String getInstalledApps() {
            JSONArray arr = new JSONArray();
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> packages = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            for (ApplicationInfo app : packages) {
                if (app.packageName.equals(getPackageName())) continue;
                if (pm.getLaunchIntentForPackage(app.packageName) != null) {
                    try {
                        JSONObject obj = new JSONObject();
                        obj.put("name", pm.getApplicationLabel(app).toString());
                        obj.put("packageName", app.packageName);
                        obj.put("icon", drawableToBase64(pm.getApplicationIcon(app)));
                        arr.put(obj);
                    } catch (Exception ignored) {}
                }
            }
            return arr.toString();
        }

        @JavascriptInterface
        public boolean launchApp(String pkg) {
            try {
                Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                    return true;
                }
            } catch (Exception ignored) {}
            return false;
        }

        @JavascriptInterface
        public boolean hasAllFilesAccess() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return Environment.isExternalStorageManager();
            }
            return true;
        }

        @JavascriptInterface
        public void requestAllFilesAccess() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                try {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                }
            }
        }

        @JavascriptInterface
        public void requestNotificationAccess() {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }

        @JavascriptInterface
        public String getNotifications() {
            return NotifListener.getAllNotificationsJson();
        }

        @JavascriptInterface
        public void clearNotifications() {
            NotifListener.clearAll();
        }

        @JavascriptInterface
        public void openAndroidSettings(String action) {
            try {
                startActivity(new Intent(action != null && !action.isEmpty() ? action : Settings.ACTION_SETTINGS));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }

        @JavascriptInterface
        public String getRootPath() {
            return Environment.getExternalStorageDirectory().getAbsolutePath();
        }

        @JavascriptInterface
        public String getStorageInfo() {
            try {
                File path = Environment.getExternalStorageDirectory();
                StatFs stat = new StatFs(path.getPath());
                long total = stat.getTotalBytes();
                long free = stat.getAvailableBytes();
                long used = total - free;
                JSONObject o = new JSONObject();
                o.put("total", total);
                o.put("used", used);
                o.put("free", free);
                o.put("percent", total > 0 ? Math.round((used * 100.0) / total) : 0);
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public String listFiles(String path) {
            JSONArray arr = new JSONArray();
            try {
                File dir = (path == null || path.isEmpty() || path.equals("/"))
                        ? Environment.getExternalStorageDirectory()
                        : new File(path);
                File[] files = dir.listFiles();
                if (files != null) {
                    Arrays.sort(files, new Comparator<File>() {
                        @Override
                        public int compare(File a, File b) {
                            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                            return a.getName().compareToIgnoreCase(b.getName());
                        }
                    });
                    for (File f : files) {
                        JSONObject o = new JSONObject();
                        o.put("name", f.getName());
                        o.put("path", f.getAbsolutePath());
                        o.put("isDir", f.isDirectory());
                        o.put("size", f.length());
                        o.put("lastModified", f.lastModified());
                        arr.put(o);
                    }
                }
            } catch (Exception ignored) {}
            return arr.toString();
        }

        @JavascriptInterface
        public String readFileBase64(String filePath) {
            try {
                File file = new File(filePath);
                if (!file.exists() || file.isDirectory() || file.length() > 15 * 1024 * 1024) return "";
                FileInputStream fis = new FileInputStream(file);
                byte[] data = new byte[(int) file.length()];
                int read = fis.read(data);
                fis.close();
                if (read <= 0) return "";
                String ext = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(file).toString());
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext != null ? ext.toLowerCase() : "");
                if (mime == null) mime = "application/octet-stream";
                return "data:" + mime + ";base64," + Base64.encodeToString(data, Base64.NO_WRAP);
            } catch (Exception e) {
                return "";
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
    }
}

