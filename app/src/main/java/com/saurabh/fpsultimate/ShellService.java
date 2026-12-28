package com.saurabh.fpsultimate;

import java.io.*;

/** Runs inside Shizuku's process with shell (adb) permission. */
public class ShellService extends IShell.Stub {
    @Override public String run(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) out.append(line).append('\n');
            }
            p.waitFor();
            return out.toString().trim();
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        }
    }
    @Override public void destroy() { System.exit(0); }
}
