package com.aazid.hyperdesk;

import android.app.Notification;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

public class NotifListener extends NotificationListenerService {
    public static final List<JSONObject> notifHistory = new ArrayList<>();

    private String iconToBase64(Drawable drawable) {
        try {
            int size = 64;
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            if (drawable instanceof BitmapDrawable && ((BitmapDrawable) drawable).getBitmap() != null) {
                Bitmap scaled = Bitmap.createScaledBitmap(((BitmapDrawable) drawable).getBitmap(), size, size, true);
                canvas.drawBitmap(scaled, 0, 0, null);
            } else {
                drawable.setBounds(0, 0, size, size);
                drawable.draw(canvas);
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 85, baos);
            return "data:image/png;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getPackageName().equals(getPackageName())) return;
        try {
            Notification notif = sbn.getNotification();
            if (notif == null || notif.extras == null) return;

            Bundle extras = notif.extras;
            CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textCs = extras.getCharSequence(Notification.EXTRA_TEXT);
            if (titleCs == null && textCs == null) return;

            String title = titleCs != null ? titleCs.toString() : "";
            String text = textCs != null ? textCs.toString() : "";

            PackageManager pm = getPackageManager();
            String appName = sbn.getPackageName();
            String appIcon = "";
            try {
                appName = pm.getApplicationLabel(pm.getApplicationInfo(sbn.getPackageName(), 0)).toString();
                appIcon = iconToBase64(pm.getApplicationIcon(sbn.getPackageName()));
            } catch (Exception ignored) {}

            JSONObject obj = new JSONObject();
            obj.put("id", sbn.getKey());
            obj.put("packageName", sbn.getPackageName());
            obj.put("appName", appName);
            obj.put("appIcon", appIcon);
            obj.put("title", title);
            obj.put("text", text);
            obj.put("time", sbn.getPostTime());

            synchronized (notifHistory) {
                notifHistory.removeIf(item -> item.optString("id").equals(sbn.getKey()));
                notifHistory.add(0, obj);
                if (notifHistory.size() > 20) notifHistory.remove(notifHistory.size() - 1);
            }

            MainActivity.pushNotifToWeb(getAllNotificationsJson());
        } catch (Exception ignored) {}
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        synchronized (notifHistory) {
            notifHistory.removeIf(item -> item.optString("id").equals(sbn.getKey()));
        }
        MainActivity.pushNotifToWeb(getAllNotificationsJson());
    }

    public static String getAllNotificationsJson() {
        JSONArray arr = new JSONArray();
        synchronized (notifHistory) {
            for (JSONObject o : notifHistory) arr.put(o);
        }
        return arr.toString();
    }

    public static void clearAll() {
        synchronized (notifHistory) {
            notifHistory.clear();
        }
    }
}
