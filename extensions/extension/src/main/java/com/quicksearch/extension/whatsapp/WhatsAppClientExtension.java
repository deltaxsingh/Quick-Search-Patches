package com.quicksearch.extension.whatsapp;

import android.app.Application;

/**
 * Runtime helpers injected into Quick Search for third-party WhatsApp client support (e.g. Wupp).
 *
 * - Normalizes WhatsApp JIDs and local contact phone numbers to international E.164 format using
 *   Quick Search's bundled libphonenumber so clients like Wupp (which construct JIDs directly from
 *   the wa.me digits) open the exact conversation even for locally-formatted contacts.
 * - Redirects official WhatsApp ("com.whatsapp") chat launches to the configured client package
 *   while leaving WhatsApp Business ("com.whatsapp.w4b") untouched.
 */
@SuppressWarnings("unused")
public final class WhatsAppClientExtension {
    private static final String OFFICIAL_WHATSAPP_PACKAGE = "com.whatsapp";

    private WhatsAppClientExtension() {
    }

    /**
     * Patched at patch-time via returnEarly(targetPackageName) to return the configured package
     * (default: "com.wupp.app").
     */
    public static String getTargetPackageName() {
        return "com.wupp.app";
    }

    /**
     * Redirects "com.whatsapp" (or null/blank) to the configured client package, while leaving
     * other packages such as WhatsApp Business ("com.whatsapp.w4b") untouched.
     */
    public static String redirectPackageIfOfficialWhatsApp(String packageName) {
        if (packageName == null || packageName.isEmpty() || OFFICIAL_WHATSAPP_PACKAGE.equals(packageName)) {
            return getTargetPackageName();
        }
        return packageName;
    }

    /**
     * Normalizes [rawPhoneNumber] before Quick Search builds `https://wa.me/<digits>`.
     *
     * 1. WhatsApp JIDs (`15551234567@s.whatsapp.net`) already carry the country code: extracts
     *    the digits before `@` and prefixes `+` so regional parsing never double-prefixes them.
     * 2. Numbers already starting with `+` are kept as-is.
     * 3. Local numbers without a country code are normalized to E.164 via Quick Search's bundled
     *    libphonenumber (using the device SIM/network/locale region), falling back cleanly to the
     *    original string if parsing fails.
     */
    public static String normalizePhoneNumber(Application context, String rawPhoneNumber) {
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

        if (context != null) {
            try {
                String e164 = tryFormatE164Bridge(context, trimmed);
                if (e164 != null && !e164.isEmpty()) {
                    return e164;
                }
            } catch (Throwable ignored) {
            }
        }

        return rawPhoneNumber;
    }

    /**
     * Patched at patch-time to invoke Quick Search's bundled PhoneNumberUtil
     * (resolveRegion -> parse -> isValidNumber -> format(E164)).
     * Any thrown exception (e.g. NumberParseException) is caught by [normalizePhoneNumber].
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
}
