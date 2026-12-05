package com.aazid.hyperdesk;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.widget.Toast;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private WebView webView;
    private static WebView activeWebView;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int FILE_CHOOSER_REQ = 1001;
    private static final int PERM_REQ = 1002;
    private volatile String cachedInstalledAppsJson = null;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hideSystemUI();

        webView = new WebView(this);
        activeWebView = webView;
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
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
        s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0");

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams fileChooserParams) {
                if (filePathCallback != null) {
                    try { filePathCallback.onReceiveValue(null); } catch (Exception ignored) {}
                }
                filePathCallback = callback;

                String[] acceptTypes = fileChooserParams != null ? fileChooserParams.getAcceptTypes() : null;
                boolean allowMultiple = fileChooserParams != null && fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;

                String mime = "*/*";
                if (acceptTypes != null && acceptTypes.length > 0) {
                    String joined = String.join(",", acceptTypes).toLowerCase();
                    if (joined.contains("image") && !joined.contains("video") && !joined.contains("*/*")) {
                        mime = "image/*";
                    } else if (joined.contains("video") && !joined.contains("image") && !joined.contains("*/*")) {
                        mime = "video/*";
                    } else if (acceptTypes[0] != null && !acceptTypes[0].trim().isEmpty()) {
                        mime = acceptTypes[0].trim();
                    }
                }

                try {
                    Intent contentIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    contentIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    contentIntent.setType(mime);
                    if (allowMultiple) {
                        contentIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    }

                    Intent chooser = Intent.createChooser(contentIntent, "Pilih File atau Galeri");
                    if ("image/*".equals(mime) || "video/*".equals(mime)) {
                        Intent pickIntent = new Intent(Intent.ACTION_PICK);
                        pickIntent.setType(mime);
                        if (allowMultiple) {
                            pickIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        }
                        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{ pickIntent });
                    }
                    startActivityForResult(chooser, FILE_CHOOSER_REQ);
                    return true;
                } catch (Exception e) {
                    if (filePathCallback != null) {
                        filePathCallback.onReceiveValue(null);
                        filePathCallback = null;
                    }
                    return false;
                }
            }
        });

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        // Pre-warm daftar aplikasi di background thread agar UI tidak macet saat boot
        preloadInstalledAppsAsync();

        webView.loadUrl("file:///android_asset/index.html");
    }

    private void preloadInstalledAppsAsync() {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                String json = buildInstalledAppsJson();
                cachedInstalledAppsJson = json;
                if (activeWebView != null) {
                    activeWebView.post(new Runnable() {
                        @Override
                        public void run() {
                            if (activeWebView != null) {
                                activeWebView.evaluateJavascript(
                                    "if(window.hdSyncAndroidAppIcons){window.hdSyncAndroidAppIcons(false);}",
                                    null
                                );
                            }
                        }
                    });
                }
            }
        });
    }

    private String buildInstalledAppsJson() {
        JSONArray arr = new JSONArray();
        try {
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
        } catch (Exception ignored) {}
        return arr.toString();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ) {
            if (filePathCallback != null) {
                Uri[] results = null;
                if (resultCode == Activity.RESULT_OK && data != null) {
                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        results = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    } else if (data.getData() != null) {
                        results = new Uri[]{ data.getData() };
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    private void hideSystemUI() {
        Window window = getWindow();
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
            int size = 72;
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
            bitmap.compress(Bitmap.CompressFormat.WEBP, 82, baos);
            return "data:image/webp;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    public class AndroidBridge {
        @JavascriptInterface
        public String getInstalledApps() {
            if (cachedInstalledAppsJson != null) {
                return cachedInstalledAppsJson;
            }
            preloadInstalledAppsAsync();
            return "[]";
        }

        @JavascriptInterface
        public void refreshInstalledApps() {
            preloadInstalledAppsAsync();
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
        public void requestMediaPermissions() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                MainActivity.this.requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS
                }, PERM_REQ);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                MainActivity.this.requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                }, PERM_REQ);
            }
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
        public void enableImmersive() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    hideSystemUI();
                }
            });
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
                if (!file.exists() || file.isDirectory() || file.length() > 25 * 1024 * 1024) return "";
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

        @JavascriptInterface
        public boolean saveBase64File(String dirPath, String fileName, String base64Data) {
            try {
                File dir = (dirPath == null || dirPath.isEmpty())
                        ? new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HyperDesk")
                        : new File(dirPath);
                if (!dir.exists()) dir.mkdirs();
                String cleanB64 = base64Data;
                int commaIdx = base64Data.indexOf(',');
                if (commaIdx >= 0) cleanB64 = base64Data.substring(commaIdx + 1);
                byte[] bytes = Base64.decode(cleanB64, Base64.DEFAULT);
                File outFile = new File(dir, fileName);
                FileOutputStream fos = new FileOutputStream(outFile);
                fos.write(bytes);
                fos.flush();
                fos.close();
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void openFile(String filePath) {
            try {
                File file = new File(filePath);
                if (!file.exists()) return;
                String ext = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(file).toString());
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext != null ? ext.toLowerCase() : "");
                if (mime == null) mime = "*/*";
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(Uri.fromFile(file), mime);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(intent, "Buka dengan"));
            } catch (Exception ignored) {}
        }

        // ─── HyperDesk update: permission & settings openers ───
        @JavascriptInterface
        public void openNotificationAccessSettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    try {
                        startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e2) {
                        requestNotificationAccess();
                    }
                }
            });
        }

        @JavascriptInterface
        public void openAllFilesAccessSettings() {
            runOnUiThread(() -> requestAllFilesAccess());
        }

        @JavascriptInterface
        public void openManageAllFilesAccess() {
            openAllFilesAccessSettings();
        }

        @JavascriptInterface
        public void openDefaultLauncherSettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e2) {
                        openAndroidSettings(Settings.ACTION_SETTINGS);
                    }
                }
            });
        }

        @JavascriptInterface
        public void openAppSettings() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    i.setData(Uri.parse("package:" + getPackageName()));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void openSystemAction(String action) {
            runOnUiThread(() -> {
                try {
                    String a = action == null ? "" : action.trim().toLowerCase();
                    Intent i;
                    switch (a) {
                        case "notifications":
                        case "notification":
                            i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                            break;
                        case "all_files":
                        case "manage_storage":
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                                i.setData(Uri.parse("package:" + getPackageName()));
                            } else {
                                i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                i.setData(Uri.parse("package:" + getPackageName()));
                            }
                            break;
                        case "home":
                        case "default_home":
                            i = new Intent(Settings.ACTION_HOME_SETTINGS);
                            break;
                        case "wifi":
                            i = new Intent(Settings.ACTION_WIFI_SETTINGS);
                            break;
                        case "bluetooth":
                            i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
                            break;
                        case "location":
                            i = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                            break;
                        case "write_settings":
                            i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS);
                            i.setData(Uri.parse("package:" + getPackageName()));
                            break;
                        default:
                            i = new Intent(Settings.ACTION_SETTINGS);
                            break;
                    }
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void openInAppBrowser(String url) {
            runOnUiThread(() -> {
                try {
                    String u = url == null ? "" : url.trim();
                    if (u.isEmpty()) u = "https://www.google.com";
                    if (!u.startsWith("http://") && !u.startsWith("https://")) {
                        if (u.contains(".") && !u.contains(" ")) u = "https://" + u;
                        else u = "https://www.google.com/search?q=" + Uri.encode(u);
                    }
                    u = u.replace("igu=1&", "").replace("&igu=1", "").replace("?igu=1", "");
                    Intent i = new Intent(MainActivity.this, BrowserActivity.class);
                    i.putExtra(BrowserActivity.EXTRA_URL, u);
                    startActivity(i);
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) {}
            });
        }

        /** Buka APK sebagai floating/freeform — hindari FLAG_ACTIVITY_LAUNCH_ADJACENT (itu split screen). */
        @JavascriptInterface
        public void launchFreeform(String packageName) {
            if (packageName == null || packageName.isEmpty()) return;
            runOnUiThread(() -> startAppFloating(packageName));
        }

        private void startAppFloating(String packageName) {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
                if (launch == null) {
                    Toast.makeText(MainActivity.this, "App tidak ditemukan", Toast.LENGTH_SHORT).show();
                    return;
                }
                // JANGAN FLAG_ACTIVITY_LAUNCH_ADJACENT (itu split screen)
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);

                int w = getResources().getDisplayMetrics().widthPixels;
                int h = getResources().getDisplayMetrics().heightPixels;
                // Jendela mengambang ~70% lebar, di tengah-atas (gaya pop-up / floating)
                int bw = Math.max(w * 70 / 100, 360);
                int bh = Math.max(h * 62 / 100, 420);
                if (bw > w - 24) bw = w - 24;
                if (bh > h - 48) bh = h - 48;
                int left = (w - bw) / 2;
                int top = Math.max(24, h / 12);
                android.graphics.Rect bounds = new android.graphics.Rect(left, top, left + bw, top + bh);

                boolean started = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    // Coba beberapa windowing mode: FREEFORM=5, lalu fallback options OEM
                    int[] modes = new int[]{5, 5};
                    for (int mode : modes) {
                        try {
                            ActivityOptions opts = ActivityOptions.makeBasic();
                            try {
                                ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class)
                                        .invoke(opts, mode);
                            } catch (Throwable t1) {
                                try {
                                    opts.getClass().getMethod("setLaunchWindowingMode", int.class)
                                            .invoke(opts, mode);
                                } catch (Throwable ignored) {}
                            }
                            try {
                                ActivityOptions.class.getMethod("setLaunchBounds", android.graphics.Rect.class)
                                        .invoke(opts, bounds);
                            } catch (Throwable t2) {
                                try {
                                    opts.getClass().getMethod("setLaunchBounds", android.graphics.Rect.class)
                                            .invoke(opts, bounds);
                                } catch (Throwable ignored) {}
                            }
                            startActivity(launch, opts.toBundle());
                            started = true;
                            break;
                        } catch (Throwable ignored) {}
                    }
                }
                if (!started) {
                    // Tanpa freeform API: buka task baru (bukan adjacent/split)
                    startActivity(launch);
                }
                trackNativeApp(packageName);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Gagal buka floating", Toast.LENGTH_SHORT).show();
            }
        }

        @JavascriptInterface
        public void launchViaShizuku(String packageName) {
            // Tanpa library Shizuku: coba freeform yang sama; user bisa pasang Shizuku untuk privilege penuh
            if (packageName == null || packageName.isEmpty()) return;
            runOnUiThread(() -> {
                try {
                    // Coba jalankan "am start --windowingMode 5" jika ada API shell (biasanya perlu Shizuku/root)
                    boolean ok = false;
                    try {
                        Class<?> shizuku = Class.forName("rikka.shizuku.Shizuku");
                        // Placeholder: dependency Shizuku belum digabung; fallback freeform
                        Log.i("HyperDesk", "Shizuku class detected");
                    } catch (Throwable ignored) {}
                    startAppFloating(packageName);
                    Toast.makeText(MainActivity.this,
                            "Floating (Shizuku/fallback): " + packageName,
                            Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal floating Shizuku", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void openShizukuOrInfo() {
            runOnUiThread(() -> {
                try {
                    Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                    if (i != null) {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                        return;
                    }
                } catch (Exception ignored) {}
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://shizuku.rikka.app/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Install Shizuku untuk floating penuh", Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void closeNativeApp(String packageName) {
            // UI-only remove; force-stop butuh Shizuku/root
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "Dihapus dari taskbar HyperDesk", Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void requestPermissions(String jsonOrCsv) {
            runOnUiThread(() -> {
                try {
                    java.util.ArrayList<String> list = new java.util.ArrayList<>();
                    String raw = jsonOrCsv == null ? "" : jsonOrCsv.trim();
                    if (raw.startsWith("[")) {
                        org.json.JSONArray arr = new org.json.JSONArray(raw);
                        for (int i = 0; i < arr.length(); i++) list.add(arr.getString(i));
                    } else if (!raw.isEmpty()) {
                        for (String p : raw.split("[,;\\s]+")) {
                            if (p != null && !p.trim().isEmpty()) list.add(p.trim());
                        }
                    }
                    if (list.isEmpty()) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            list.add(Manifest.permission.POST_NOTIFICATIONS);
                            list.add(Manifest.permission.READ_MEDIA_IMAGES);
                            list.add(Manifest.permission.READ_MEDIA_VIDEO);
                            list.add(Manifest.permission.READ_MEDIA_AUDIO);
                        } else {
                            list.add(Manifest.permission.READ_EXTERNAL_STORAGE);
                        }
                        list.add(Manifest.permission.RECORD_AUDIO);
                        list.add(Manifest.permission.ACCESS_FINE_LOCATION);
                        list.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                    }
                    java.util.ArrayList<String> need = new java.util.ArrayList<>();
                    for (String p : list) {
                        try {
                            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
                        } catch (Exception ignored) {}
                    }
                    if (need.isEmpty()) {
                        Toast.makeText(MainActivity.this, "Izin sudah diberikan", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    MainActivity.this.requestPermissions(need.toArray(new String[0]), PERM_REQ);
                } catch (Exception e) {
                    requestMediaPermissions();
                }
            });
        }

        @JavascriptInterface
        public void requestPermission(String permission) {
            if (permission == null || permission.trim().isEmpty()) {
                requestPermissions("[]");
                return;
            }
            requestPermissions("[\"" + permission.trim() + "\"]");
        }

        @JavascriptInterface
        public void requestMicrophonePermission() {
            requestPermission(Manifest.permission.RECORD_AUDIO);
        }

        @JavascriptInterface
        public void requestLocationPermission() {
            requestPermissions("[\"android.permission.ACCESS_FINE_LOCATION\",\"android.permission.ACCESS_COARSE_LOCATION\"]");
        }

        @JavascriptInterface
        public void requestMediaPermission() {
            requestMediaPermissions();
        }

        @JavascriptInterface
        public void requestPhotosVideosPermission() {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions("[\"android.permission.READ_MEDIA_IMAGES\",\"android.permission.READ_MEDIA_VIDEO\"]");
            } else {
                requestPermissions("[\"android.permission.READ_EXTERNAL_STORAGE\"]");
            }
        }

        @JavascriptInterface
        public void requestMusicAudioPermission() {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions("[\"android.permission.READ_MEDIA_AUDIO\"]");
            } else {
                requestPermissions("[\"android.permission.READ_EXTERNAL_STORAGE\"]");
            }
        }

        @JavascriptInterface
        public void requestPostNotificationsPermission() {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermission(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                openAppSettings();
            }
        }

        @JavascriptInterface
        public String getActiveNotifications() {
            return getNotifications();
        }

    }

    public void trackNativeApp(String pkg) {
        if (pkg == null || webView == null) return;
        final String safe = pkg.replace("\\", "\\\\").replace("'", "\\'");
        webView.post(() -> {
            try {
                webView.evaluateJavascript(
                    "try{if(typeof hdTrackNativeApp==='function')hdTrackNativeApp('" + safe + "','" + safe + "');}catch(e){}",
                    null);
            } catch (Exception ignored) {}
        });
    }

    @Override
    protected void onDestroy() {
        bgExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            try {
                webView.evaluateJavascript(
                    "try{document.body&&document.body.classList.remove('hd-hidden');var v=document.getElementById('wallpaper-video');if(v)v.play();}catch(e){}",
                    null);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
    }
}
