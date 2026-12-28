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
    static final int PINK = Color.rgb(255, 182, 205), BLACK = Color.BLACK,
            PANEL = Color.rgb(34, 22, 28), SOFT = Color.rgb(205, 185, 193);
    static final String[] NAMES = {"BGMI", "PUBG Mobile", "PUBG KR"};
    static final String[] PKGS = {"com.pubg.imobile", "com.tencent.ig", "com.pubg.krmobile"};
    static final int[] HZ = {60, 90, 120};
    static final String[] SCALES = {"1.0", "0.9", "0.8", "0.7"};

    private IShell shell;
    private RadioGroup game, hz, scale;
    private CheckBox clear, bright;
    private SeekBar level;
    private TextView status;
    private SharedPreferences prefs;
    private volatile boolean busy;
    private final StringBuilder problems = new StringBuilder();

    private final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, IBinder b) {
            shell = IShell.Stub.asInterface(b);
            say("Ready");
        }
        public void onServiceDisconnected(ComponentName n) { shell = null; say("Shizuku disconnected"); }
    };
    private final Shizuku.OnBinderReceivedListener ready = this::connect;
    private final Shizuku.OnRequestPermissionResultListener granted = (code, result) -> {
        if (result == PackageManager.PERMISSION_GRANTED) connect();
        else say("Allow FPS Ultimate inside the Shizuku app");
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        LinearLayout root = column();
        root.setPadding(40, 56, 40, 56);
        text(root, "FPS Ultimate", 36, PINK);
        status = text(root, "Start Shizuku, then allow access", 14, SOFT);

        LinearLayout c = card(root, "Game");
        game = choices(c, NAMES, "game", 0);
        c = card(root, "Refresh rate");
        hz = choices(c, new String[]{"60 Hz", "90 Hz", "120 Hz"}, "hz", 1);
        c = card(root, "Resolution");
        scale = choices(c, new String[]{"100%", "90%", "80%", "70%"}, "scale", 2);
        text(c, "Lower runs cooler and steadier, but looks softer.", 13, SOFT);

        c = card(root, "Extras");
        clear = check(c, "Close background apps before launch", "clear", true);
        bright = check(c, "Set brightness", "bright", false);
        level = new SeekBar(this);
        level.setMax(100);
        level.setProgress(prefs.getInt("level", 60));
        c.addView(level);

        button(root, "Apply and launch", true, v -> launch());
        button(root, "Optimise game code (after each update)", false, v -> compile());
        button(root, "Restore my original settings", false, v -> restore());

        c = card(root, "Set these inside the game");
        text(c, "Graphics: Smooth\nFrame rate: 90 for steadiness, 120 if offered and it holds\n"
                + "Style: Colorful or Classic, your preference\nShadows and anti-aliasing: off", 14, Color.WHITE);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BLACK);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        Shizuku.addRequestPermissionResultListener(granted);
        Shizuku.addBinderReceivedListenerSticky(ready);
    }

    private void connect() {
        try {
            if (!Shizuku.pingBinder()) { say("Shizuku isn't running. Start it, then reopen this app."); return; }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(1);
                return;
            }
            Shizuku.bindUserService(new Shizuku.UserServiceArgs(
                    new ComponentName(getPackageName(), ShellService.class.getName()))
                    .daemon(false).processNameSuffix("shell").version(2), conn);
        } catch (Throwable e) {
            say("Couldn't connect to Shizuku: " + e.getMessage());
        }
    }

    private interface Job { void run() throws Exception; }

    /** Runs shell work off the UI thread and never lets an error crash the app. */
    private void work(String message, Job job) {
        if (shell == null) { say("Not connected to Shizuku yet"); connect(); return; }
        if (busy) return;
        busy = true;
        say(message);
        new Thread(() -> {
            try { job.run(); }
            catch (Throwable e) { say("Failed: " + e.getMessage()); }
            finally { busy = false; }
        }).start();
    }

    private void step(String name, String cmd) throws RemoteException {
        String out = shell.run(cmd);
        if (out.contains("Exception") || out.startsWith("Error")) {
            problems.append("\n").append(name).append(" was blocked by the phone");
            if (out.contains("SecurityException")) problems.append(" (permission)");
        }
    }

    private void launch() {
        int g = game.getCheckedRadioButtonId(), h = hz.getCheckedRadioButtonId(),
                s = scale.getCheckedRadioButtonId(), b = level.getProgress();
        boolean kill = clear.isChecked(), light = bright.isChecked();
        prefs.edit().putInt("game", g).putInt("hz", h).putInt("scale", s).putInt("level", b)
                .putBoolean("clear", kill).putBoolean("bright", light).apply();
        String pkg = PKGS[g];
        Intent start = getPackageManager().getLaunchIntentForPackage(pkg);
        if (start == null) { say(NAMES[g] + " isn't installed"); return; }
        work("Applying...", () -> {
            problems.setLength(0);
            backup("peak", "settings get system peak_refresh_rate");
            backup("min", "settings get system min_refresh_rate");
            backup("overlay_" + pkg, "device_config get game_overlay " + pkg);
            step("Closing the game", "am force-stop " + pkg);
            step("Refresh rate", "settings put system peak_refresh_rate " + HZ[h]);
            step("Refresh rate", "settings put system min_refresh_rate " + HZ[h]);
            if (Build.VERSION.SDK_INT >= 34) {
                // Android 14+ blocks device_config for the shell, so use the game service
                if (s > 0) {
                    step("Resolution", "cmd game set --downscale " + SCALES[s] + " " + pkg);
                    step("Game mode", "cmd game mode custom " + pkg);
                } else {
                    step("Resolution", "cmd game reset " + pkg);
                    step("Performance mode", "cmd game mode performance " + pkg);
                }
            } else {
                step("Resolution", "device_config put game_overlay " + pkg + " mode=2"
                        + (s > 0 ? ",downscaleFactor=" + SCALES[s] : ""));
                step("Performance mode", "cmd game mode performance " + pkg);
            }
            if (light) {
                backup("bmode", "settings get system screen_brightness_mode");
                backup("bvalue", "settings get system screen_brightness");
                step("Auto brightness", "settings put system screen_brightness_mode 0");
                step("Brightness", "cmd display set-brightness " + Math.max(b, 5) / 100f);
            }
            if (kill) step("Background cleanup", "am kill-all");
            if (problems.length() == 0) {
                say("Applied");
                runOnUiThread(() -> startActivity(start));
            } else {
                say("Some settings didn't apply:" + problems
                        + "\n\nIn Developer options, turn on \"Disable permission monitoring\" "
                        + "(OnePlus, Oppo) or \"USB debugging (Security settings)\" (Xiaomi), "
                        + "restart Shizuku and try again. You can open the game yourself.");
            }
        });
    }

    private void compile() {
        String pkg = PKGS[game.getCheckedRadioButtonId()];
        work("Optimising. This can take a few minutes, keep the app open.", () ->
                say("Result: " + shell.run("cmd package compile -m speed -f " + pkg)));
    }

    private void backup(String key, String cmd) throws RemoteException {
        if (prefs.contains(key)) return;
        String old = shell.run(cmd);
        if (!old.contains("Exception") && !old.startsWith("Error")) prefs.edit().putString(key, old).commit();
    }

    private void restore() {
        work("Restoring...", () -> {
            put("peak", "settings put system peak_refresh_rate ", "settings delete system peak_refresh_rate");
            put("min", "settings put system min_refresh_rate ", "settings delete system min_refresh_rate");
            put("bvalue", "settings put system screen_brightness ", "settings delete system screen_brightness");
            put("bmode", "settings put system screen_brightness_mode ", "settings delete system screen_brightness_mode");
            for (String pkg : PKGS) {
                if (!prefs.contains("overlay_" + pkg)) continue;
                if (Build.VERSION.SDK_INT >= 34) {
                    shell.run("cmd game reset " + pkg);
                    prefs.edit().remove("overlay_" + pkg).commit();
                } else {
                    put("overlay_" + pkg, "device_config put game_overlay " + pkg + " ",
                            "device_config delete game_overlay " + pkg);
                }
                shell.run("cmd game mode standard " + pkg);
            }
            say("Original settings restored");
        });
    }

    private void put(String key, String set, String delete) throws RemoteException {
        String old = prefs.getString(key, null);
        if (old == null) return;
        shell.run(old.isEmpty() || old.equals("null") ? delete : set + "'" + old + "'");
        prefs.edit().remove(key).commit();
    }

    private void say(String s) { runOnUiThread(() -> status.setText(s)); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private GradientDrawable shape(int color, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(40);
        d.setStroke(3, stroke);
        return d;
    }

    private void add(LinearLayout parent, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = 28;
        parent.addView(v, lp);
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = column();
        c.setPadding(36, 28, 36, 28);
        c.setBackground(shape(PANEL, PANEL));
        text(c, title, 18, PINK);
        add(parent, c);
        return c;
    }

    private TextView text(LinearLayout parent, String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, 8, 0, 8);
        parent.addView(t);
        return t;
    }

    private RadioGroup choices(LinearLayout parent, String[] items, String key, int def) {
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < items.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(i);
            b.setText(items[i]);
            b.setTextColor(Color.WHITE);
            g.addView(b, new RadioGroup.LayoutParams(0, -2, 1));
        }
        g.check(prefs.getInt(key, def));
        parent.addView(g);
        return g;
    }

    private CheckBox check(LinearLayout parent, String label, String key, boolean def) {
        CheckBox b = new CheckBox(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setChecked(prefs.getBoolean(key, def));
        parent.addView(b);
        return b;
    }

    private void button(LinearLayout parent, String label, boolean main, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(main ? BLACK : PINK);
        b.setBackground(shape(main ? PINK : BLACK, PINK));
        b.setOnClickListener(action);
        add(parent, b);
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(ready);
        Shizuku.removeRequestPermissionResultListener(granted);
        super.onDestroy();
    }
}
