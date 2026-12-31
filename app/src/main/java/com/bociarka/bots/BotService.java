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
    private TextView status, slotText, login, logView;
    private int slot = 1;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("bots", "Boty", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "bots")
                .setContentTitle("Nova Bot działa")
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
        bubble = text("N", 22, ACCENT_DARK);
        bubble.setTypeface(Typeface.DEFAULT_BOLD);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable circle = shape(ACCENT, ACCENT, 0);
        circle.setShape(GradientDrawable.OVAL);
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

    private static int color(String hex) { return Color.parseColor(hex); }

    private static final int ACCENT = Color.parseColor("#00E5A0"), ACCENT_DARK = Color.parseColor("#062018");
    private static final int TEXT = Color.parseColor("#EAEAF5"), LABEL = Color.parseColor("#63638A");

    private GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView text(String value, int size, int textColor) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(textColor);
        return t;
    }

    private LinearLayout.LayoutParams full() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(6);
        return p;
    }

    private EditText field(LinearLayout parent, String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(type);
        e.setTextSize(14);
        e.setTextColor(TEXT);
        e.setHintTextColor(color("#55556E"));
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        e.setBackground(shape(color("#10101A"), color("#27273C"), 10));
        parent.addView(e, full());
        return e;
    }

    /** style: primary, ghost, flat, danger */
    private TextView button(String label, String style, Runnable action) {
        int fill = color("#1B1B2C"), stroke = color("#27273C"), ink = TEXT;
        if (style.equals("primary")) { fill = ACCENT; stroke = ACCENT; ink = ACCENT_DARK; }
        if (style.equals("ghost")) { fill = color("#101A16"); stroke = color("#1E5C48"); ink = ACCENT; }
        if (style.equals("danger")) { fill = color("#241319"); stroke = color("#5A2733"); ink = color("#FF5470"); }
        TextView b = text(label, 13, ink);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setBackground(shape(fill, stroke, 10));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void row(LinearLayout parent, View... views) {
        LinearLayout line = new LinearLayout(this);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) p.leftMargin = dp(6);
            line.addView(views[i], p);
        }
        parent.addView(line, full());
    }

    private void section(LinearLayout parent, String name) {
        TextView t = text(name, 11, LABEL);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(10), 0, 0);
        parent.addView(t);
    }

    private String slotName() { return "K" + slot; }

    private Bot current() { return bots.get(slotName()); }

    private void openMenu() {
        SharedPreferences prefs = getSharedPreferences("settings", MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(14));

        LinearLayout title = new LinearLayout(this);
        title.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text("NOVA BOT", 17, ACCENT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        title.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = button("✕", "flat", this::closeMenu);
        title.addView(close, new LinearLayout.LayoutParams(dp(42), -2));
        box.addView(title);
        status = text("● OFFLINE", 12, LABEL);
        box.addView(status);

        slotText = button("", "flat", () -> {});
        row(box, button("‹", "flat", () -> turn(-1)), slotText, button("›", "flat", () -> turn(1)));

        section(box, "SERWER");
        EditText host = field(box, "IP serwera", prefs.getString("host", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText port = field(box, "Port", prefs.getString("port", "19132"), InputType.TYPE_CLASS_NUMBER);
        Runnable remember = () -> prefs.edit().putString("host", host.getText().toString().trim())
                .putString("port", port.getText().toString().trim()).apply();
        row(box, button("CONNECT", "primary", () -> {
            remember.run();
            addBot(slotName(), host.getText().toString().trim(), port.getText().toString().trim());
        }), button("STOP", "danger", () -> {
            Bot b = bots.remove(slotName());
            if (b != null) b.stop();
            refresh();
        }));
        login = button("LOGIN MS: otwórz stronę logowania", "ghost", () -> {
            Bot b = current();
            if (b == null || b.loginUrl == null) return;
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(b.loginUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            closeMenu();
        });
        box.addView(login, full());
        row(box, button("WEJDŹ WSZYSTKIM", "ghost", () -> {
            remember.run();
            // tylko sloty, które mają już zapisane konto
            for (int i = 1; i <= MAX_BOTS; i++) {
                Bot b = bots.get("K" + i);
                if (new File(getFilesDir(), "accounts/K" + i + ".json").exists() && (b == null || b.finished))
                    addBot("K" + i, host.getText().toString().trim(), port.getText().toString().trim());
            }
        }), button("STOP WSZYSTKIE", "danger", () -> {
            for (Bot b : bots.values()) b.stop();
            bots.clear();
            refresh();
        }));

        section(box, "CZAT");
        EditText chat = field(box, "Napisz wiadomość na czacie…", "", InputType.TYPE_CLASS_TEXT);
        box.addView(button("WYŚLIJ", "primary", () -> {
            Bot b = current();
            String message = chat.getText().toString().trim();
            if (message.isEmpty()) return;
            if (b != null && b.say(message)) chat.setText("");
            else toast("Ten bot nie jest na serwerze");
        }), full());

        section(box, "GRACZ");
        EditText target = field(box, "Nick gracza (chodzenie za nim)", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        row(box, button("IDŹ ZA", "primary", () -> move(Motion.Mode.FOLLOW, target.getText().toString().trim())),
                button("SPACERUJ", "ghost", () -> move(Motion.Mode.WANDER, "")),
                button("STÓJ", "flat", () -> move(Motion.Mode.STAND, "")));

        section(box, "LOG");
        logView = text("", 11, color("#8A8AA5"));
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(dp(10), dp(8), dp(10), dp(8));
        logView.setBackground(shape(color("#10101A"), color("#27273C"), 10));
        box.addView(logView, full());
        box.addView(button("WYŁĄCZ APLIKACJĘ", "danger", this::stopSelf), full());

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(shape(color("#F20E0E18"), color("#27273C"), 16));
        scroll.addView(box);

        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        // bez FLAG_NOT_FOCUSABLE, żeby działała klawiatura
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                Math.min(dp(340), (int) (m.widthPixels * 0.85)), (int) (m.heightPixels * 0.9),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        menu = scroll;
        wm.addView(menu, p);
        refresh();
    }

    private void turn(int step) {
        slot = (slot - 1 + step + MAX_BOTS) % MAX_BOTS + 1;
        refresh();
    }

    private void move(Motion.Mode mode, String name) {
        Bot b = current();
        if (b == null || b.finished) { toast("Ten bot nie jest na serwerze"); return; }
        if (mode == Motion.Mode.FOLLOW && name.isEmpty()) { toast("Wpisz nick gracza"); return; }
        b.followName = name;
        b.mode = mode;
        b.log(mode == Motion.Mode.FOLLOW ? "idzie za: " + name : mode == Motion.Mode.WANDER ? "spaceruje" : "stoi");
    }

    private void closeMenu() {
        if (menu != null) wm.removeView(menu);
        menu = null;
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void addBot(String name, String host, String portText) {
        int port;
        try { port = Integer.parseInt(portText); } catch (NumberFormatException e) { toast("Zły port"); return; }
        if (host.isEmpty() || port < 1 || port > 65535) { toast("Podaj IP i port serwera"); return; }
        Bot old = bots.get(name);
        if (old != null && !old.finished) { toast("To konto już jest włączone"); return; }
        File accounts = new File(getFilesDir(), "accounts");
        accounts.mkdirs();
        Bot bot = new Bot(name);
        bots.put(name, bot);
        bot.start(accounts, host, port, group);
        refresh();
    }

    private void refresh() {
        if (menu == null) return;
        Bot bot = current();
        int online = 0;
        for (Bot b : bots.values()) if (!b.finished) online++;
        slotText.setText("KONTO " + slot + "/" + MAX_BOTS);
        boolean active = bot != null && !bot.finished;
        status.setText("● " + (bot == null ? "OFFLINE" : bot.status) + "   (włączone: " + online + ")");
        status.setTextColor(active ? ACCENT : LABEL);
        login.setVisibility(bot != null && bot.loginUrl != null ? View.VISIBLE : View.GONE);
        String log = bot == null ? "" : bot.logText();
        if (!log.contentEquals(logView.getText())) logView.setText(log);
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
