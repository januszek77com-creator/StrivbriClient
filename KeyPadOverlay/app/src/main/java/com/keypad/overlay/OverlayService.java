package com.keypad.overlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class OverlayService extends Service {

    private WindowManager wm;
    private final List<View> views = new ArrayList<View>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Process su;
    private OutputStream out;
    private String mode = "shizuku";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, buildNotification());
        removeAll();

        String keys = intent != null ? intent.getStringExtra("keys") : null;
        if (keys == null || keys.trim().length() == 0) {
            keys = "R";
        }

        String m = intent != null ? intent.getStringExtra("mode") : null;
        mode = "root".equals(m) ? "root" : "shizuku";

        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        openShell();

        int size = dp(56);
        int x = dp(16);
        int y = dp(120);
        for (String token : keys.split(",")) {
            String label = token.trim().toUpperCase();
            int code = keyCode(label);
            if (code < 0) {
                continue;
            }
            addButton(label, code, size, x, y);
            y += size + dp(8);
        }
        return START_NOT_STICKY;
    }

    private Notification buildNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    "keypad", "KeyPad Overlay", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE))
                    .createNotificationChannel(ch);
            b = new Notification.Builder(this, "keypad");
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle("KeyPad Overlay dziala");
        b.setContentText("Kwadraty sa wlaczone");
        b.setSmallIcon(android.R.drawable.ic_dialog_info);
        return b.build();
    }

    private void openShell() {
        try {
            if ("root".equals(mode)) {
                su = Runtime.getRuntime().exec("su");
            } else {
                su = newShizukuProcess();
            }
            out = su.getOutputStream();
        } catch (Exception e) {
            out = null;
            toast("Brak dostepu (" + mode + "): " + e.getMessage());
        }
    }

    private Process newShizukuProcess() throws Exception {
        if (!Shizuku.pingBinder()) {
            throw new IllegalStateException("Shizuku nie dziala");
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            throw new IllegalStateException("brak zgody Shizuku");
        }
        Method m = Shizuku.class.getDeclaredMethod(
                "newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        return (Process) m.invoke(null, new Object[]{new String[]{"sh"}, null, null});
    }

    private void toast(final String msg) {
        new Handler(getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(OverlayService.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void sendKey(final int code) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (out == null) {
                        openShell();
                    }
                    if (out != null) {
                        out.write(("input keyevent " + code + "\n").getBytes());
                        out.flush();
                    }
                } catch (Exception e) {
                    out = null;
                }
            }
        });
    }

    private void addButton(String label, final int code, int size, int x, int y) {
        final TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(18);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        bg.setStroke(dp(2), Color.WHITE);
        bg.setCornerRadius(dp(8));
        tv.setBackground(bg);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = x;
        lp.y = y;

        final int slop = ViewConfiguration.get(this).getScaledTouchSlop() * 2;
        tv.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startX;
            private int startY;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        dragged = false;
                        tv.setAlpha(0.6f);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX;
                        float dy = e.getRawY() - downY;
                        if (dragged || Math.abs(dx) > slop || Math.abs(dy) > slop) {
                            dragged = true;
                            lp.x = startX + (int) dx;
                            lp.y = startY + (int) dy;
                            wm.updateViewLayout(tv, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        tv.setAlpha(1f);
                        if (!dragged) {
                            sendKey(code);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        tv.setAlpha(1f);
                        return true;
                    default:
                        return true;
                }
            }
        });

        try {
            wm.addView(tv, lp);
            views.add(tv);
        } catch (Exception ex) {
            toast("Nie mozna dodac kwadratu: " + ex.getMessage());
        }
    }

    private void removeAll() {
        if (wm != null) {
            for (View v : views) {
                try {
                    wm.removeView(v);
                } catch (Exception ignored) {
                }
            }
        }
        views.clear();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static int keyCode(String s) {
        if (s.length() == 1) {
            char c = s.charAt(0);
            if (c >= 'A' && c <= 'Z') {
                return KeyEvent.KEYCODE_A + (c - 'A');
            }
            if (c >= '0' && c <= '9') {
                return KeyEvent.KEYCODE_0 + (c - '0');
            }
            return -1;
        }
        if (s.equals("SPACE")) return KeyEvent.KEYCODE_SPACE;
        if (s.equals("ENTER")) return KeyEvent.KEYCODE_ENTER;
        if (s.equals("ESC") || s.equals("ESCAPE")) return KeyEvent.KEYCODE_ESCAPE;
        if (s.equals("TAB")) return KeyEvent.KEYCODE_TAB;
        if (s.equals("SHIFT")) return KeyEvent.KEYCODE_SHIFT_LEFT;
        if (s.equals("CTRL")) return KeyEvent.KEYCODE_CTRL_LEFT;
        if (s.equals("ALT")) return KeyEvent.KEYCODE_ALT_LEFT;
        if (s.equals("UP")) return KeyEvent.KEYCODE_DPAD_UP;
        if (s.equals("DOWN")) return KeyEvent.KEYCODE_DPAD_DOWN;
        if (s.equals("LEFT")) return KeyEvent.KEYCODE_DPAD_LEFT;
        if (s.equals("RIGHT")) return KeyEvent.KEYCODE_DPAD_RIGHT;
        if (s.length() >= 2 && s.charAt(0) == 'F') {
            try {
                int n = Integer.parseInt(s.substring(1));
                if (n >= 1 && n <= 12) {
                    return KeyEvent.KEYCODE_F1 + (n - 1);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    @Override
    public void onDestroy() {
        removeAll();
        try {
            if (out != null) {
                out.write("exit\n".getBytes());
                out.flush();
            }
        } catch (IOException ignored) {
        }
        if (su != null) {
            su.destroy();
        }
        executor.shutdown();
        super.onDestroy();
    }
}
