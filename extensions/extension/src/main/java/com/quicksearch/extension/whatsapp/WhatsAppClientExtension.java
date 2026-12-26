package com.quicksearch.extension.whatsapp;

import android.app.Application;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import java.util.List;

import com.quicksearch.extension.config.PatchConfig;
import com.quicksearch.extension.config.PatchDebugLog;

/**
 * Runtime helpers for redirecting Quick Search's WhatsApp contact shortcuts,
 * contact data intents, and WhatsApp app shortcuts to a configured third-party client (e.g. Wupp).
 */
@SuppressWarnings("unused")
public final class WhatsAppClientExtension {
    private static final String TAG = "WhatsAppRedirect";
    private static final String WHATSAPP_PROFILE_MIME =
            "vnd.android.cursor.item/vnd.com.whatsapp.profile";

    private WhatsAppClientExtension() {
    }

    /**
     * Returns the currently configured WhatsApp client package (live from PatchConfig).
     */
    public static String getTargetPackageName() {
        return PatchConfig.getWhatsAppPackageName();
    }

    /**
     * Returns the currently configured WhatsApp client package, initializing PatchConfig if needed.
     */
    public static String getTargetPackageName(Context context) {
        return PatchConfig.getWhatsAppPackageName(context);
    }

    /**
     * Redirects "com.whatsapp" (or null/blank) to the configured client package while leaving
     * WhatsApp Business ("com.whatsapp.w4b") untouched.
     */
    public static String redirectPackageIfOfficialWhatsApp(String packageName) {
        if (packageName == null
                || packageName.isEmpty()
                || PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(packageName)) {
            return PatchConfig.getWhatsAppPackageName();
        }
        return packageName;
    }

    /**
     * Live runtime check for ContactButtonResolver.resolveForContact.
     */
    public static boolean isAllowUnsyncedContactsEnabled() {
        return PatchConfig.isAllowUnsyncedContactsEnabled();
    }

    /**
     * Called from WhatsAppActions.openWhatsAppChat(onShowToast, context, phoneNumber, packageName).
     *
     * Handles normalizing the phone number (JID / + / E.164 via Quick Search's libphonenumber) and
     * launching the configured third-party client directly (trying `https://wa.me/<digits>` then
     * `whatsapp://send?phone=<digits>`), with full debug logging.
     *
     * Returns true if the chat launch was handled by this helper (so the original method returns true),
     * or false to let Quick Search's original WhatsApp/WhatsApp Business implementation run.
     */
    public static boolean tryOpenThirdPartyWhatsAppChat(
            Application context,
            String rawPhoneNumber,
            String requestedPackage
    ) {
        if (context == null) {
            return false;
        }
        PatchConfig.init(context);

        if (PatchConfig.WHATSAPP_BUSINESS_PACKAGE.equals(requestedPackage)) {
            PatchDebugLog.log(context, TAG,
                    "openWhatsAppChat: WhatsApp Business requested, leaving untouched (raw=" + maskPhone(rawPhoneNumber) + ")");
            return false;
        }

        String targetPkg = PatchConfig.getWhatsAppPackageName(context);
        PatchDebugLog.log(context, TAG,
                "openWhatsAppChat: requestedPkg=" + requestedPackage
                        + ", targetPkg=" + targetPkg
                        + ", raw=" + rawPhoneNumber);

        if (PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(targetPkg)) {
            PatchDebugLog.log(context, TAG, "openWhatsAppChat: target is official com.whatsapp, using stock path");
            return false;
        }

        return launchThirdPartyChatByPhone(context, rawPhoneNumber, targetPkg, "openWhatsAppChat");
    }

    /**
     * Called from ContactDataIntentLauncher.launchContactDataIntent(context, dataId, packageName, mimeType, flags).
     *
     * Logs every contact data intent in debug mode, and redirects WhatsApp chat profile intents
     * (`vnd.android.cursor.item/vnd.com.whatsapp.profile`) to the configured third-party client
     * by resolving DATA1 from ContactsContract.Data.
     *
     * Leaves voice/video call MIME types untouched.
     */
    public static boolean tryInterceptContactDataIntent(
            Application context,
            Long dataId,
            String packageName,
            String mimeType,
            int defaultMask
    ) {
        if (context == null) {
            return false;
        }
        PatchConfig.init(context);

        String effectivePkg = (defaultMask & 4) != 0 ? null : packageName;
        String effectiveMime = (defaultMask & 8) != 0 ? null : mimeType;

        PatchDebugLog.log(context, TAG,
                "launchContactDataIntent: dataId=" + dataId
                        + ", pkg=" + effectivePkg
                        + ", mime=" + effectiveMime);

        if (!WHATSAPP_PROFILE_MIME.equals(effectiveMime)) {
            return false;
        }

        String targetPkg = PatchConfig.getWhatsAppPackageName(context);
        if (PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(targetPkg)) {
            return false;
        }

        if (dataId == null) {
            PatchDebugLog.log(context, TAG, "launchContactDataIntent: dataId is null");
            return false;
        }

        String data1 = queryContactData1(context, dataId);
        PatchDebugLog.log(context, TAG, "launchContactDataIntent: resolved DATA1=" + data1 + " for dataId=" + dataId);
        if (data1 == null || data1.trim().isEmpty()) {
            return false;
        }

        return launchThirdPartyChatByPhone(context, data1, targetPkg, "ContactDataIntent");
    }

    /**
     * Called from ShortcutLaunch.launchLauncherAppsShortcut right before
     * `launcherApps.startShortcut(targetPackage, shortcutId, ...)`.
     *
     * Logs every LauncherApps shortcut tap in debug mode. When a user taps an official WhatsApp
     * dynamic conversation shortcut (e.g. from the App Shortcuts results section) and shortcut
     * redirection is enabled, resolves the target phone number (from shortcutId JID or contact
     * display name) and opens the conversation directly in the configured third-party client.
     *
     * Returns true if handled (caller should return null = success without calling startShortcut).
     */
    public static boolean tryInterceptLauncherShortcut(
            Context context,
            String shortcutPackage,
            String shortcutId,
            String shortLabel,
            String longLabel
    ) {
        if (context == null) {
            return false;
        }
        PatchConfig.init(context);

        PatchDebugLog.log(context, TAG,
                "LauncherShortcut: pkg=" + shortcutPackage
                        + ", id=" + shortcutId
                        + ", shortLabel=" + shortLabel
                        + ", longLabel=" + longLabel);

        if (!PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(shortcutPackage)) {
            return false;
        }

        String targetPkg = PatchConfig.getWhatsAppPackageName(context);
        if (PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(targetPkg)) {
            return false;
        }
        if (!PatchConfig.isRedirectWhatsAppShortcutsEnabled(context)) {
            PatchDebugLog.log(context, TAG, "LauncherShortcut: redirect disabled in Patches settings");
            return false;
        }

        // Skip WhatsApp group / broadcast / newsletter shortcuts (cannot be opened via phone wa.me).
        if (shortcutId != null) {
            String lowerId = shortcutId.toLowerCase();
            if (lowerId.endsWith("@g.us")
                    || lowerId.endsWith("@broadcast")
                    || lowerId.endsWith("@newsletter")) {
                PatchDebugLog.log(context, TAG, "LauncherShortcut: skipping non-DM JID " + shortcutId);
                return false;
            }
        }

        // 1. Try extracting phone JID directly from shortcutId (e.g. "15551234567@s.whatsapp.net").
        String candidatePhone = extractPhoneFromShortcutId(shortcutId);
        if (candidatePhone != null) {
            PatchDebugLog.log(context, TAG, "LauncherShortcut: extracted phone from shortcutId -> " + candidatePhone);
            return launchThirdPartyChatByPhone(context, candidatePhone, targetPkg, "LauncherShortcut(jid)");
        }

        // 2. Fallback: look up contact phone number by exact display name from shortLabel / longLabel.
        String displayName = (shortLabel != null && !shortLabel.trim().isEmpty())
                ? shortLabel.trim()
                : (longLabel != null ? longLabel.trim() : null);
        if (displayName != null && !displayName.isEmpty()) {
            String matchedPhone = lookupContactPhoneByDisplayName(context, displayName);
            PatchDebugLog.log(context, TAG,
                    "LauncherShortcut: displayName='" + displayName + "' contact lookup -> " + matchedPhone);
            if (matchedPhone != null) {
                return launchThirdPartyChatByPhone(context, matchedPhone, targetPkg, "LauncherShortcut(name)");
            }
        }

        PatchDebugLog.log(context, TAG,
                "LauncherShortcut: could not map shortcutId=" + shortcutId
                        + " / label=" + displayName + " to a phone number; falling back to stock shortcut");
        return false;
    }

    /**
     * Logs ContactActionHandler.handleContactMethod / launchWhatsAppButton calls when Debug Mode is on.
     */
    public static void logContactAction(String source, String detail) {
        PatchDebugLog.log(TAG, source + ": " + detail);
    }

    /**
     * Logs ContactActionHandler.performContactButton resolution when Debug Mode is enabled,
     * including whether a WhatsApp action fell back to SMS/Call and the contact's synced methods.
     */
    public static void logContactButtonResolution(
            Object requestedAction,
            Object resolvedAction,
            boolean isPrimary,
            List<?> contactMethods
    ) {
        if (!PatchConfig.isDebugModeEnabled()) {
            return;
        }
        String reqStr = String.valueOf(requestedAction);
        String resStr = String.valueOf(resolvedAction);
        boolean fellBack = !reqStr.equals(resStr);
        StringBuilder sb = new StringBuilder();
        sb.append("performContactButton: requested=").append(reqStr)
                .append(", resolved=").append(resStr);
        if (fellBack) {
            sb.append(" [FALLBACK]");
        }
        sb.append(", isPrimary=").append(isPrimary)
                .append(", allowUnsynced=").append(PatchConfig.isAllowUnsyncedContactsEnabled())
                .append(", targetPkg=").append(PatchConfig.getWhatsAppPackageName())
                .append(", methods=").append(summarizeContactMethods(contactMethods));
        PatchDebugLog.log(TAG, sb.toString());
    }

    private static String summarizeContactMethods(List<?> methods) {
        if (methods == null) {
            return "null";
        }
        if (methods.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        int max = Math.min(methods.size(), 12);
        for (int i = 0; i < max; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            Object item = methods.get(i);
            if (item == null) {
                sb.append("null");
                continue;
            }
            String s = item.toString();
            int paren = s.indexOf('(');
            if (paren > 0) {
                String typeName = s.substring(0, paren);
                sb.append(typeName);
                if ("CustomApp".equals(typeName)) {
                    int pkgIdx = s.indexOf("packageName=");
                    if (pkgIdx >= 0) {
                        int start = pkgIdx + "packageName=".length();
                        int end = s.indexOf(',', start);
                        if (end < 0) {
                            end = s.indexOf(')', start);
                        }
                        if (end > start) {
                            sb.append('(').append(s, start, end).append(')');
                        }
                    }
                }
            } else {
                sb.append(s);
            }
        }
        if (methods.size() > max) {
            sb.append(", +").append(methods.size() - max).append(" more");
        }
        sb.append(']');
        return sb.toString();
    }

    /**
     * Normalizes [rawPhoneNumber] before constructing `https://wa.me/<digits>`.
     */
    public static String normalizePhoneNumber(Context context, String rawPhoneNumber) {
        if (rawPhoneNumber == null) {
            return null;
        }
        String trimmed = rawPhoneNumber.trim();
        if (trimmed.isEmpty()) {
            return rawPhoneNumber;
        }

        int atIndex = trimmed.indexOf('@');
        if (atIndex > 0) {
            String digits = extractDigits(trimmed.substring(0, atIndex));
            if (digits.length() >= 7 && digits.length() <= 15) {
                return "+" + digits;
            }
        }

        if (trimmed.startsWith("+")) {
            return trimmed;
        }

        Context appCtx = context != null ? context.getApplicationContext() : PatchConfig.getAppContext();
        if (appCtx instanceof Application) {
            try {
                String e164 = tryFormatE164Bridge((Application) appCtx, trimmed);
                if (e164 != null && !e164.isEmpty()) {
                    PatchDebugLog.log(context, TAG, "E.164 normalized '" + trimmed + "' -> '" + e164 + "'");
                    return e164;
                }
            } catch (Throwable t) {
                PatchDebugLog.log(context, TAG, "E.164 normalization failed for '" + trimmed + "': " + t);
            }
        }

        return rawPhoneNumber;
    }

    private static boolean launchThirdPartyChatByPhone(
            Context context,
            String rawPhoneNumber,
            String targetPkg,
            String source
    ) {
        String normalized = normalizePhoneNumber(context, rawPhoneNumber);
        String digits = normalized != null ? extractDigits(normalized) : "";
        if (digits.length() < 7 || digits.length() > 15) {
            PatchDebugLog.log(context, TAG,
                    source + ": invalid digit count (" + digits.length() + ") for raw='"
                            + rawPhoneNumber + "', normalized='" + normalized + "'");
            return false;
        }

        PackageManager pm = context.getPackageManager();
        String[] uris = new String[]{
                "https://wa.me/" + digits,
                "whatsapp://send?phone=" + digits
        };

        for (String uriStr : uris) {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uriStr));
            intent.setPackage(targetPkg);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

            ComponentName resolved = null;
            try {
                resolved = intent.resolveActivity(pm);
            } catch (Throwable t) {
                PatchDebugLog.log(context, TAG, source + ": resolveActivity error for " + uriStr + ": " + t);
            }

            PatchDebugLog.log(context, TAG,
                    source + ": trying uri=" + uriStr
                            + ", pkg=" + targetPkg
                            + ", resolved=" + (resolved != null ? resolved.flattenToShortString() : "NULL"));

            if (resolved == null) {
                continue;
            }

            try {
                context.startActivity(intent);
                PatchDebugLog.log(context, TAG,
                        source + ": SUCCESS launched " + resolved.flattenToShortString() + " with " + uriStr);
                return true;
            } catch (Throwable t) {
                PatchDebugLog.log(context, TAG,
                        source + ": startActivity threw for " + uriStr + " in " + targetPkg + ": " + t);
            }
        }

        // Last-resort direct startActivity without resolveActivity gate in case package visibility differs.
        try {
            String waMe = "https://wa.me/" + digits;
            Intent fallback = new Intent(Intent.ACTION_VIEW, Uri.parse(waMe));
            fallback.setPackage(targetPkg);
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(fallback);
            PatchDebugLog.log(context, TAG, source + ": SUCCESS (direct startActivity) pkg=" + targetPkg + ", uri=" + waMe);
            return true;
        } catch (Throwable t) {
            PatchDebugLog.log(context, TAG,
                    source + ": FAILED all attempts for pkg=" + targetPkg + ", digits=" + digits + ": " + t);
            return false;
        }
    }

    private static String extractPhoneFromShortcutId(String shortcutId) {
        if (shortcutId == null || shortcutId.trim().isEmpty()) {
            return null;
        }
        String trimmed = shortcutId.trim();
        int atIdx = trimmed.indexOf('@');
        if (atIdx > 0) {
            String userPart = trimmed.substring(0, atIdx);
            String domain = trimmed.substring(atIdx + 1).toLowerCase();
            if ("s.whatsapp.net".equals(domain) || "c.us".equals(domain)) {
                String digits = extractDigits(userPart);
                if (digits.length() >= 7 && digits.length() <= 15) {
                    return "+" + digits;
                }
            }
            return null;
        }
        // Check if shortcutId itself is purely digits/phone punctuation (not an opaque hash).
        boolean onlyPhoneChars = true;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (!(c >= '0' && c <= '9') && c != '+' && c != '-' && c != ' ') {
                onlyPhoneChars = false;
                break;
            }
        }
        if (onlyPhoneChars) {
            String digits = extractDigits(trimmed);
            if (digits.length() >= 7 && digits.length() <= 15) {
                return trimmed;
            }
        }
        return null;
    }

    private static String queryContactData1(Context context, long dataId) {
        Cursor cursor = null;
        try {
            ContentResolver cr = context.getContentResolver();
            cursor = cr.query(
                    ContactsContract.Data.CONTENT_URI,
                    new String[]{ContactsContract.Data.DATA1},
                    ContactsContract.Data._ID + " = ?",
                    new String[]{String.valueOf(dataId)},
                    null
            );
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Throwable t) {
            PatchDebugLog.log(context, TAG, "queryContactData1 failed: " + t);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static String lookupContactPhoneByDisplayName(Context context, String displayName) {
        Cursor cursor = null;
        try {
            ContentResolver cr = context.getContentResolver();
            // First try synced WhatsApp profile row for exact display name (already has country code JID!).
            cursor = cr.query(
                    ContactsContract.Data.CONTENT_URI,
                    new String[]{ContactsContract.Data.DATA1},
                    ContactsContract.Data.DISPLAY_NAME_PRIMARY + " = ? COLLATE NOCASE AND "
                            + ContactsContract.Data.MIMETYPE + " = ?",
                    new String[]{displayName, WHATSAPP_PROFILE_MIME},
                    null
            );
            if (cursor != null && cursor.moveToFirst()) {
                String jid = cursor.getString(0);
                if (jid != null && !jid.trim().isEmpty()) {
                    return jid;
                }
            }
        } catch (Throwable t) {
            PatchDebugLog.log(context, TAG, "lookupContactPhoneByDisplayName (WA row) failed: " + t);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Throwable ignored) {
                }
            }
        }

        // Second fallback: regular phone number row for exact display name.
        Cursor phoneCursor = null;
        try {
            ContentResolver cr = context.getContentResolver();
            phoneCursor = cr.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER},
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY + " = ? COLLATE NOCASE",
                    new String[]{displayName},
                    null
            );
            if (phoneCursor != null && phoneCursor.moveToFirst()) {
                return phoneCursor.getString(0);
            }
        } catch (Throwable t) {
            PatchDebugLog.log(context, TAG, "lookupContactPhoneByDisplayName (Phone row) failed: " + t);
        } finally {
            if (phoneCursor != null) {
                try {
                    phoneCursor.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /**
     * Patched at patch-time to invoke Quick Search's bundled PhoneNumberUtil
     * (resolveRegion -> parse -> isValidNumber -> format(E164)).
     */
    private static String tryFormatE164Bridge(Application context, String phoneNumber) {
        return null;
    }

    private static String extractDigits(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String maskPhone(String raw) {
        return raw == null ? "null" : raw;
    }
}
