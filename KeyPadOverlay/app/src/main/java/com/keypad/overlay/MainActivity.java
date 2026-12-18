package com.keypad.overlay;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    private EditText keys;
    private RadioButton shizukuBtn;
    private RadioButton rootBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView info = new TextView(this);
        info.setText("Klawisze oddzielone przecinkami, np. R,F,Q,E,SPACE,SHIFT,F5.\n"
                + "Dotkniecie kwadratu = nacisniecie klawisza. "
                + "Przeciagnij kwadrat, zeby zmienic jego miejsce.");
        root.addView(info);

        final SharedPreferences sp = getSharedPreferences("cfg", MODE_PRIVATE);
        keys = new EditText(this);
        keys.setText(sp.getString("keys", "R,F,Q,E"));
        root.addView(keys);

        RadioGroup group = new RadioGroup(this);
        shizukuBtn = new RadioButton(this);
        shizukuBtn.setText("Shizuku (bez roota)");
        shizukuBtn.setId(View.generateViewId());
        rootBtn = new RadioButton(this);
        rootBtn.setText("Root (su)");
        rootBtn.setId(View.generateViewId());
        group.addView(shizukuBtn);
        group.addView(rootBtn);
        if ("root".equals(sp.getString("mode", "shizuku"))) {
            rootBtn.setChecked(true);
        } else {
            shizukuBtn.setChecked(true);
        }
        root.addView(group);

        Button start = new Button(this);
        start.setText("Start");
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this,
                            "Wlacz zezwolenie na wyswietlanie nad innymi aplikacjami",
                            Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                    return;
                }
                String value = keys.getText().toString();
                String mode = rootBtn.isChecked() ? "root" : "shizuku";
                sp.edit().putString("keys", value).putString("mode", mode).apply();
                Intent i = new Intent(MainActivity.this, OverlayService.class);
                i.putExtra("keys", value);
                i.putExtra("mode", mode);
                if (Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(i);
                } else {
                    startService(i);
                }
            }
        });
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopService(new Intent(MainActivity.this, OverlayService.class));
            }
        });
        root.addView(stop);

        Button test = new Button(this);
        test.setText("Sprawdz dostep");
        test.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (rootBtn.isChecked()) {
                    checkRoot();
                } else {
                    checkShizuku();
                }
            }
        });
        root.addView(test);

        setContentView(root);
    }

    private void checkShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("Shizuku nie dziala. Otworz aplikacje Shizuku i uruchom ja.");
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                toast("Shizuku dziala i ma zgode - gotowe");
            } else {
                Shizuku.requestPermission(1);
                toast("Zezwol na dostep w oknie Shizuku, potem sprawdz jeszcze raz");
            }
        } catch (Throwable t) {
            toast("Shizuku niedostepne: " + t.getMessage());
        }
    }

    private void checkRoot() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                try {
                    Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line = r.readLine();
                    p.waitFor();
                    result = (line != null && line.contains("uid=0"))
                            ? "Root dziala: " + line : "Brak roota";
                } catch (Exception e) {
                    result = "Brak roota (su niedostepne)";
                }
                final String msg = result;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        toast(msg);
                    }
                });
            }
        }).start();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
