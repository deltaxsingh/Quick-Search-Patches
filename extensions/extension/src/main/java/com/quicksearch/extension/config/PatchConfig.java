package com.quicksearch.extension.config;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent runtime configuration for Quick Search Morphe patches.
 *
 * Patch-time defaults are baked into [getDefaultWhatsAppPackageName] and
 * [getDefaultAllowUnsyncedContacts], and can be overridden live from the
 * in-app Settings -> Patches menu without re-patching.
 */
@SuppressWarnings("unused")
public final class PatchConfig {
    private static final String PREFS_NAME = "quick_search_patches_prefs";
    private static final String KEY_WHATSAPP_PACKAGE = "whatsapp_package_name";
    private static final String KEY_ALLOW_UNSYNCED_CONTACTS = "allow_unsynced_contacts";
    private static final String KEY_REDIRECT_WHATSAPP_SHORTCUTS = "redirect_whatsapp_shortcuts";
    private static final String KEY_DEBUG_MODE = "debug_mode";

    public static final String OFFICIAL_WHATSAPP_PACKAGE = "com.whatsapp";
    public static final String WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b";
    public static final String WUPP_PACKAGE = "com.wupp.app";

    private static volatile boolean initialized = false;
    private static volatile String whatsAppPackageName = null;
    private static volatile boolean allowUnsyncedContacts = false;
    private static volatile boolean redirectWhatsAppShortcuts = true;
    private static volatile boolean debugMode = false;
    private static volatile Context appContext = null;

    private PatchConfig() {
    }

    /**
     * Patched at patch-time via returnEarly(defaultPackage).
     */
    public static String getDefaultWhatsAppPackageName() {
        return WUPP_PACKAGE;
    }

    /**
     * Patched at patch-time via returnEarly(defaultBoolean).
     */
    public static boolean getDefaultAllowUnsyncedContacts() {
        return false;
    }

    /**
     * Initializes runtime config from SharedPreferences and syncs in-memory state.
     * Safe to call repeatedly from MainActivity, OverlayActivity, or any hook.
     */
    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        appContext = app;
        if (initialized) {
            return;
        }
        synchronized (PatchConfig.class) {
            if (initialized) {
                return;
            }
            SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String defaultPkg = sanitizePackage(getDefaultWhatsAppPackageName());
            String storedPkg = prefs.getString(KEY_WHATSAPP_PACKAGE, defaultPkg);
            whatsAppPackageName = sanitizePackage(storedPkg);
            allowUnsyncedContacts = prefs.getBoolean(
                    KEY_ALLOW_UNSYNCED_CONTACTS,
                    getDefaultAllowUnsyncedContacts()
            );
            redirectWhatsAppShortcuts = prefs.getBoolean(KEY_REDIRECT_WHATSAPP_SHORTCUTS, true);
            debugMode = prefs.getBoolean(KEY_DEBUG_MODE, false);
            initialized = true;
            syncContactActionProviderSafely(whatsAppPackageName);
        }
    }

    public static Context getAppContext() {
        return appContext;
    }

    public static String getWhatsAppPackageName() {
        String current = whatsAppPackageName;
        if (current != null && !current.isEmpty()) {
            return current;
        }
        return sanitizePackage(getDefaultWhatsAppPackageName());
    }

    public static String getWhatsAppPackageName(Context context) {
        init(context);
        return getWhatsAppPackageName();
    }

    public static void setWhatsAppPackageName(Context context, String packageName) {
        init(context);
        String sanitized = sanitizePackage(packageName);
        whatsAppPackageName = sanitized;
        if (appContext != null) {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_WHATSAPP_PACKAGE, sanitized)
                    .apply();
        }
        syncContactActionProviderSafely(sanitized);
        PatchDebugLog.log(context, "Config", "WhatsApp target package set to: " + sanitized);
    }

    public static boolean isAllowUnsyncedContactsEnabled() {
        if (!initialized) {
            return getDefaultAllowUnsyncedContacts();
        }
        return allowUnsyncedContacts;
    }

    public static boolean isAllowUnsyncedContactsEnabled(Context context) {
        init(context);
        return allowUnsyncedContacts;
    }

    public static void setAllowUnsyncedContactsEnabled(Context context, boolean enabled) {
        init(context);
        allowUnsyncedContacts = enabled;
        if (appContext != null) {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_ALLOW_UNSYNCED_CONTACTS, enabled)
                    .apply();
        }
        PatchDebugLog.log(context, "Config", "Allow unsynced contacts set to: " + enabled);
    }

    public static boolean isRedirectWhatsAppShortcutsEnabled() {
        if (!initialized) {
            return true;
        }
        return redirectWhatsAppShortcuts;
    }

    public static boolean isRedirectWhatsAppShortcutsEnabled(Context context) {
        init(context);
        return redirectWhatsAppShortcuts;
    }

    public static void setRedirectWhatsAppShortcutsEnabled(Context context, boolean enabled) {
        init(context);
        redirectWhatsAppShortcuts = enabled;
        if (appContext != null) {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_REDIRECT_WHATSAPP_SHORTCUTS, enabled)
                    .apply();
        }
        PatchDebugLog.log(context, "Config", "Redirect WhatsApp app shortcuts set to: " + enabled);
    }

    public static boolean isDebugModeEnabled() {
        return debugMode;
    }

    public static boolean isDebugModeEnabled(Context context) {
        init(context);
        return debugMode;
    }

    public static void setDebugModeEnabled(Context context, boolean enabled) {
        init(context);
        debugMode = enabled;
        if (appContext != null) {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_DEBUG_MODE, enabled)
                    .apply();
        }
        if (enabled) {
            PatchDebugLog.log(context, "Config", "Debug mode enabled");
        }
    }

    public static boolean isThirdPartyWhatsAppActive() {
        String pkg = getWhatsAppPackageName();
        return pkg != null && !pkg.isEmpty() && !OFFICIAL_WHATSAPP_PACKAGE.equals(pkg);
    }

    /**
     * Patched at patch-time by RedirectWhatsAppClientPatch to update
     * ContactActionProvider.WHATSAPP.packageName in memory without reflection.
     */
    private static void syncContactActionProviderBridge(String packageName) {
        // Populated by RedirectWhatsAppClientPatch when enabled.
    }

    private static void syncContactActionProviderSafely(String packageName) {
        try {
            syncContactActionProviderBridge(packageName);
        } catch (Throwable ignored) {
        }
    }

    private static String sanitizePackage(String packageName) {
        if (packageName == null) {
            return WUPP_PACKAGE;
        }
        String trimmed = packageName.trim();
        return trimmed.isEmpty() ? WUPP_PACKAGE : trimmed;
    }
}
