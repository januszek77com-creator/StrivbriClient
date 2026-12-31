package com.bociarka.bots;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;

/** Trzyma boty przy życiu i rysuje kółko E z menu. */
public class BotService extends Service {
    private static final int MAX_BOTS = 20;

    private final Map<String, Bot> bots = new LinkedHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final EventLoopGroup group = new NioEventLoopGroup(2);
    private WindowManager wm;
    private PowerManager.WakeLock wakeLock;
    private TextView bubble;
    private View menu;
    private LinearLayout list;
    private TextView count;
    private String shown = "";

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("bots", "Boty", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "bots")
                .setContentTitle("Bociarka Bots działa")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);

        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bociarka:bots");
        wakeLock.acquire(12 * 60 * 60 * 1000L);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        addBubble();
        handler.post(tick);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void addBubble() {
        bubble = new TextView(this);
        bubble.setText("E");
        bubble.setTextSize(24);
        bubble.setTypeface(null, Typeface.BOLD);
        bubble.setTextColor(Color.WHITE);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor("#DD1F9D55"));
        bubble.setBackground(circle);

        WindowManager.LayoutParams p = new WindowManager.LayoutParams(dp(54), dp(54),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = dp(8);
        p.y = dp(180);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy;
            float tx, ty;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    sx = p.x; sy = p.y; tx = e.getRawX(); ty = e.getRawY(); moved = false;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    int dx = (int) (e.getRawX() - tx), dy = (int) (e.getRawY() - ty);
                    if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true;
                    if (moved) { p.x = sx + dx; p.y = sy + dy; wm.updateViewLayout(bubble, p); }
                } else if (e.getAction() == MotionEvent.ACTION_UP && !moved) {
                    if (menu == null) openMenu(); else closeMenu();
                }
                return true;
            }
        });
        wm.addView(bubble, p);
    }

    private EditText field(String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(type);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.GRAY);
        return e;
    }

    private Button button(String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void openMenu() {
        SharedPreferences prefs = getSharedPreferences("settings", MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(10));

        count = new TextView(this);
        count.setTextSize(18);
        count.setTextColor(Color.parseColor("#3DDC84"));
        box.addView(count);

        EditText host = field("Adres serwera", prefs.getString("host", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText port = field("Port", prefs.getString("port", "19132"), InputType.TYPE_CLASS_NUMBER);
        EditText name = field("Nazwa konta, np. konto1", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(host);
        box.addView(port);
        box.addView(name);
        box.addView(button("Włącz bota", () -> {
            prefs.edit().putString("host", host.getText().toString().trim()).putString("port", port.getText().toString().trim()).apply();
            addBot(name.getText().toString().trim(), host.getText().toString().trim(), port.getText().toString().trim());
        }));
        box.addView(button("Rozłącz wszystkie", () -> {
            for (Bot b : bots.values()) b.stop();
            bots.clear();
        }));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list);
        box.addView(button("Zamknij menu", this::closeMenu));
        box.addView(button("Wyłącz aplikację", this::stopSelf));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#F2111418"));
        scroll.addView(box);

        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        // bez FLAG_NOT_FOCUSABLE, żeby działała klawiatura
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                Math.min(dp(360), (int) (m.widthPixels * 0.85)), (int) (m.heightPixels * 0.85),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        menu = scroll;
        shown = "";
        wm.addView(menu, p);
        refresh();
    }

    private void closeMenu() {
        if (menu != null) wm.removeView(menu);
        menu = null;
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void addBot(String name, String host, String portText) {
        if (!name.matches("[A-Za-z0-9_-]{1,24}")) { toast("Nazwa konta: litery, cyfry, _ lub -"); return; }
        int port;
        try { port = Integer.parseInt(portText); } catch (NumberFormatException e) { toast("Zły port"); return; }
        if (host.isEmpty() || port < 1 || port > 65535) { toast("Podaj adres i port serwera"); return; }
        Bot old = bots.get(name);
        if (old != null && !old.finished) { toast("To konto już jest włączone"); return; }
        if (old == null && bots.size() >= MAX_BOTS) { toast("Limit " + MAX_BOTS + " botów"); return; }
        File accounts = new File(getFilesDir(), "accounts");
        accounts.mkdirs();
        Bot bot = new Bot(name);
        bots.put(name, bot);
        bot.start(accounts, host, port, group);
        refresh();
    }

    private void refresh() {
        if (menu == null) return;
        count.setText("Boty " + bots.size() + "/" + MAX_BOTS);
        StringBuilder state = new StringBuilder("-");
        for (Bot b : bots.values()) state.append(b.name).append(b.status).append(b.loginUrl);
        if (state.toString().equals(shown)) return;
        shown = state.toString();
        list.removeAllViews();
        for (Bot bot : bots.values()) {
            TextView t = new TextView(this);
            t.setTextColor(Color.WHITE);
            t.setPadding(0, dp(10), 0, 0);
            t.setText(bot.name + ": " + bot.status);
            list.addView(t);
            String url = bot.loginUrl;
            if (url != null) list.addView(button("Otwórz logowanie Microsoft", () -> {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                closeMenu();
            }));
            list.addView(button("Usuń " + bot.name, () -> {
                bot.stop();
                bots.remove(bot.name);
                refresh();
            }));
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        for (Bot b : bots.values()) b.stop();
        bots.clear();
        closeMenu();
        if (bubble != null) wm.removeView(bubble);
        if (wakeLock.isHeld()) wakeLock.release();
        group.shutdownGracefully();
        super.onDestroy();
    }
}
