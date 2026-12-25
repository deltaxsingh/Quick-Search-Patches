package com.quicksearch.extension.config;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

/**
 * Lightweight debug logger for Quick Search patches.
 *
 * Writes timestamped entries to an in-memory ring buffer, Android logcat, and an internal
 * log file (`filesDir/morphe_patches_debug.log`) whenever Debug Mode is enabled in
 * Settings -> Patches.
 */
@SuppressWarnings("unused")
public final class PatchDebugLog {
    private static final String LOGCAT_TAG = "QuickSearchPatches";
    private static final String LOG_FILE_NAME = "morphe_patches_debug.log";
    private static final int MAX_MEMORY_ENTRIES = 300;
    private static final long MAX_FILE_BYTES = 64 * 1024;

    private static final Deque<String> ringBuffer = new ArrayDeque<>(MAX_MEMORY_ENTRIES);
    private static final Object LOCK = new Object();

    private PatchDebugLog() {
    }

    public static void log(Context context, String tag, String message) {
        if (context != null) {
            PatchConfig.init(context);
        }
        if (!PatchConfig.isDebugModeEnabled()) {
            return;
        }
        appendEntry(context != null ? context : PatchConfig.getAppContext(), tag, message);
    }

    public static void log(String tag, String message) {
        if (!PatchConfig.isDebugModeEnabled()) {
            return;
        }
        appendEntry(PatchConfig.getAppContext(), tag, message);
    }

    private static void appendEntry(Context context, String tag, String message) {
        String timestamp = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = timestamp + " [" + tag + "] " + message;
        Log.d(LOGCAT_TAG, line);

        synchronized (LOCK) {
            if (ringBuffer.size() >= MAX_MEMORY_ENTRIES) {
                ringBuffer.removeFirst();
            }
            ringBuffer.addLast(line);

            if (context != null) {
                writeLineToFile(context, line);
            }
        }
    }

    private static void writeLineToFile(Context context, String line) {
        try {
            File file = new File(context.getFilesDir(), LOG_FILE_NAME);
            if (file.exists() && file.length() > MAX_FILE_BYTES) {
                // Keep the second half of the file so recent logs stay intact.
                String existing = readFileFully(file);
                int cut = existing.length() / 2;
                int nextNl = existing.indexOf('\n', cut);
                String trimmed = (nextNl >= 0 && nextNl + 1 < existing.length())
                        ? existing.substring(nextNl + 1)
                        : "";
                try (FileOutputStream fos = new FileOutputStream(file, false)) {
                    fos.write(trimmed.getBytes(StandardCharsets.UTF_8));
                }
            }
            try (FileOutputStream fos = new FileOutputStream(file, true)) {
                fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    public static String getLogsWithDiagnostics(Context context) {
        if (context != null) {
            PatchConfig.init(context);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== Quick Search Patches Debug Report ===\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" (Android ").append(Build.VERSION.RELEASE)
                .append(", API ").append(Build.VERSION.SDK_INT).append(")\n");

        Context ctx = context != null ? context : PatchConfig.getAppContext();
        if (ctx != null) {
            PackageManager pm = ctx.getPackageManager();
            sb.append("Quick Search: ").append(getPackageVersion(pm, ctx.getPackageName())).append("\n");

            String targetPkg = PatchConfig.getWhatsAppPackageName();
            sb.append("Configured WhatsApp pkg: ").append(targetPkg)
                    .append(" (installed=").append(isPackageInstalled(pm, targetPkg))
                    .append(", version=").append(getPackageVersion(pm, targetPkg)).append(")\n");
            sb.append("Target wa.me handler: ").append(resolveHandler(pm, "https://wa.me/15551234567", targetPkg)).append("\n");
            sb.append("Target whatsapp://send handler: ").append(resolveHandler(pm, "whatsapp://send?phone=15551234567", targetPkg)).append("\n");
            sb.append("Official com.whatsapp installed: ").append(isPackageInstalled(pm, PatchConfig.OFFICIAL_WHATSAPP_PACKAGE)).append("\n");
        }

        sb.append("Allow unsynced contacts: ").append(PatchConfig.isAllowUnsyncedContactsEnabled()).append("\n");
        sb.append("Redirect WhatsApp shortcuts: ").append(PatchConfig.isRedirectWhatsAppShortcutsEnabled()).append("\n");
        sb.append("Debug mode: ").append(PatchConfig.isDebugModeEnabled()).append("\n");
        sb.append("=== Log Entries ===\n");

        String body = readLogBody(ctx);
        if (body.isEmpty()) {
            sb.append("(No log entries yet. Enable Debug mode, trigger a contact shortcut or search engine, then reopen Patches settings.)\n");
        } else {
            sb.append(body);
        }
        return sb.toString();
    }

    public static void clear(Context context) {
        synchronized (LOCK) {
            ringBuffer.clear();
            Context ctx = context != null ? context : PatchConfig.getAppContext();
            if (ctx != null) {
                try {
                    File file = new File(ctx.getFilesDir(), LOG_FILE_NAME);
                    if (file.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        file.delete();
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String readLogBody(Context context) {
        synchronized (LOCK) {
            if (context != null) {
                File file = new File(context.getFilesDir(), LOG_FILE_NAME);
                if (file.exists() && file.length() > 0) {
                    String content = readFileFully(file);
                    if (!content.isEmpty()) {
                        return content;
                    }
                }
            }
            if (ringBuffer.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (String line : ringBuffer) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    private static String readFileFully(File file) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    private static boolean isPackageInstalled(PackageManager pm, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static String getPackageVersion(PackageManager pm, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "none";
        try {
            PackageInfo info = pm.getPackageInfo(pkg, 0);
            long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode()
                    : info.versionCode;
            return info.versionName + " (" + code + ")";
        } catch (Throwable ignored) {
            return "not-installed";
        }
    }

    private static String resolveHandler(PackageManager pm, String uriString, String pkg) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uriString));
            intent.setPackage(pkg);
            ComponentName cn = intent.resolveActivity(pm);
            return cn != null ? cn.flattenToShortString() : "NONE";
        } catch (Throwable t) {
            return "ERROR: " + t.getMessage();
        }
    }
}
