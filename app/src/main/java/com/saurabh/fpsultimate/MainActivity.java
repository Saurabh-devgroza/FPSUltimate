package com.saurabh.fpsultimate;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.View;
import android.widget.*;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    static final int PINK = Color.rgb(255, 182, 205), BLACK = Color.BLACK, PANEL = Color.rgb(28, 20, 24);
    static final String[] NAMES = {"BGMI", "PUBG Mobile", "PUBG Mobile KR"};
    static final String[] PKGS = {"com.pubg.imobile", "com.tencent.ig", "com.pubg.krmobile"};
    static final int[] HZ = {60, 90, 120};
    static final String[] SCALES = {"1.0", "0.9", "0.8", "0.7"};

    private IShell shell;
    private RadioGroup game, hz, scale;
    private CheckBox clear;
    private TextView status;
    private SharedPreferences prefs;

    private final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, IBinder b) {
            shell = IShell.Stub.asInterface(b);
            status.setText("Shizuku connected");
        }
        public void onServiceDisconnected(ComponentName n) { shell = null; }
    };
    private final Shizuku.OnBinderReceivedListener ready = this::connect;
    private final Shizuku.OnRequestPermissionResultListener granted = (code, result) -> connect();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);
        TextView title = text(root, "FPS Ultimate", 34);
        title.setTextColor(PINK);
        status = text(root, "Start Shizuku, then allow access", 14);

        game = group(root, "Game", NAMES, "game", 0);
        hz = group(root, "Screen refresh rate", new String[]{"60 Hz", "90 Hz", "120 Hz"}, "hz", 1);
        scale = group(root, "Render resolution (lower is cooler)",
                new String[]{"100%", "90%", "80%", "70%"}, "scale", 2);
        clear = new CheckBox(this);
        clear.setText("Close background apps first");
        clear.setTextColor(Color.WHITE);
        clear.setChecked(prefs.getBoolean("clear", true));
        root.addView(clear);

        button(root, "Apply and launch", v -> launch());
        button(root, "Restore my original settings", v -> restore());
        text(root, "In the game, pick Smooth graphics and the highest frame rate offered, "
                + "and turn off shadows and anti-aliasing.", 14);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BLACK);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        Shizuku.addRequestPermissionResultListener(granted);
        Shizuku.addBinderReceivedListenerSticky(ready);
    }

    private void connect() {
        if (!Shizuku.pingBinder()) return;
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(1);
            return;
        }
        Shizuku.bindUserService(new Shizuku.UserServiceArgs(
                new ComponentName(getPackageName(), ShellService.class.getName()))
                .daemon(false).processNameSuffix("shell").version(1), conn);
    }

    private void launch() {
        if (shell == null) { status.setText("Shizuku isn't connected. Start it and reopen the app."); connect(); return; }
        int g = game.getCheckedRadioButtonId(), h = hz.getCheckedRadioButtonId(), s = scale.getCheckedRadioButtonId();
        String pkg = PKGS[g];
        Intent start = getPackageManager().getLaunchIntentForPackage(pkg);
        if (start == null) { status.setText(NAMES[g] + " isn't installed"); return; }
        boolean kill = clear.isChecked();
        prefs.edit().putInt("game", g).putInt("hz", h).putInt("scale", s).putBoolean("clear", kill).apply();
        status.setText("Applying...");
        new Thread(() -> {
            try {
                backup("peak", "settings get system peak_refresh_rate");
                backup("min", "settings get system min_refresh_rate");
                backup("overlay_" + pkg, "device_config get game_overlay " + pkg);
                shell.run("am force-stop " + pkg);
                shell.run("settings put system peak_refresh_rate " + HZ[h]);
                shell.run("settings put system min_refresh_rate " + HZ[h]);
                String cfg = "mode=2" + (s > 0 ? ",downscaleFactor=" + SCALES[s] : "");
                String out = shell.run("device_config put game_overlay " + pkg + " " + cfg);
                out += shell.run("cmd game mode performance " + pkg);
                if (kill) shell.run("am kill-all");
                String reply = out;
                runOnUiThread(() -> {
                    status.setText(reply.isEmpty() ? "Applied" : reply);
                    startActivity(start);
                });
            } catch (RemoteException e) {
                runOnUiThread(() -> status.setText("Lost Shizuku: " + e.getMessage()));
            }
        }).start();
    }

    /** Saves the original value once, so restore never records our own changes. */
    private void backup(String key, String cmd) throws RemoteException {
        if (!prefs.contains(key)) prefs.edit().putString(key, shell.run(cmd)).commit();
    }

    private void restore() {
        if (shell == null) { status.setText("Shizuku isn't connected"); return; }
        new Thread(() -> {
            try {
                put("peak", "settings put system peak_refresh_rate ", "settings delete system peak_refresh_rate");
                put("min", "settings put system min_refresh_rate ", "settings delete system min_refresh_rate");
                for (String pkg : PKGS) {
                    if (!prefs.contains("overlay_" + pkg)) continue;
                    put("overlay_" + pkg, "device_config put game_overlay " + pkg + " ",
                            "device_config delete game_overlay " + pkg);
                    shell.run("cmd game mode standard " + pkg);
                }
                runOnUiThread(() -> status.setText("Original settings restored"));
            } catch (RemoteException e) {
                runOnUiThread(() -> status.setText("Restore failed: " + e.getMessage()));
            }
        }).start();
    }

    private void put(String key, String set, String delete) throws RemoteException {
        String old = prefs.getString(key, null);
        if (old == null) return;
        shell.run(old.isEmpty() || old.equals("null") ? delete : set + "'" + old + "'");
        prefs.edit().remove(key).commit();
    }

    private TextView text(LinearLayout parent, String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setPadding(0, 16, 0, 16);
        parent.addView(t);
        return t;
    }

    private RadioGroup group(LinearLayout parent, String label, String[] items, String key, int def) {
        text(parent, label, 18).setTextColor(PINK);
        RadioGroup g = new RadioGroup(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setCornerRadius(32);
        g.setBackground(bg);
        g.setPadding(24, 12, 24, 12);
        for (int i = 0; i < items.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(i);
            b.setText(items[i]);
            b.setTextColor(Color.WHITE);
            g.addView(b);
        }
        g.check(prefs.getInt(key, def));
        parent.addView(g);
        return g;
    }

    private void button(LinearLayout parent, String label, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(BLACK);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PINK);
        bg.setCornerRadius(64);
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = 28;
        parent.addView(b, lp);
        b.setOnClickListener(action);
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(ready);
        Shizuku.removeRequestPermissionResultListener(granted);
        super.onDestroy();
    }
}
