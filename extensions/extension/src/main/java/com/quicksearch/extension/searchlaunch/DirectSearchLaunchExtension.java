package com.quicksearch.extension.searchlaunch;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Runtime helpers injected into Quick Search to restore direct native app launching
 * for both empty queries and typed queries across built-in and custom search engines.
 */
@SuppressWarnings("unused")
public final class DirectSearchLaunchExtension {
    private static final String PREFS_NAME = "user_app_preferences";
    private static final String KEY_SEARCH_RESULTS_USE_APP = "search_results_use_app";

    private DirectSearchLaunchExtension() {
    }

    /**
     * When [query] is blank, launches the search engine's native app directly via its launcher
     * intent rather than opening a web/redirect URL in a browser.
     *
     * Checks [appPackages] first, then falls back to any installed non-browser app that claims
     * [homeUrl] or the base origin of [urlTemplate] (supporting patched/alternative apps such as
     * Morphe/ReVanced YouTube, YouTube Music, or third-party clients).
     */
    public static boolean tryLaunchEmptyQuery(
            Application context,
            String query,
            List<String> appPackages,
            String homeUrl,
            String urlTemplate
    ) {
        if (context == null) {
            return false;
        }
        if (query != null && !query.trim().isEmpty()) {
            return false;
        }

        if (launchFirstInstalledPackage(context, appPackages)) {
            return true;
        }

        String candidateUrl = resolveEmptyQueryCandidateUrl(homeUrl, urlTemplate);
        if (candidateUrl == null || !isWebUrl(candidateUrl)) {
            return false;
        }

        List<String> nonBrowserPackages = findNonBrowserPackages(context, candidateUrl);
        if (launchFirstInstalledPackage(context, nonBrowserPackages)) {
            return true;
        }

        return tryOpenUrlInPackages(context, candidateUrl, nonBrowserPackages);
    }

    /**
     * Opens [url] in a native non-browser app when one is available, bypassing Android 12+
     * App Link verification failures via explicit package targeting.
     *
     * Resolution order:
     * 1. Verified / user-default non-browser handler via FLAG_ACTIVITY_REQUIRE_NON_BROWSER (API 30+).
     * 2. Installed packages from [preferredPackages] that resolve the URL intent.
     * 3. Any installed non-browser package claiming the URL via queryIntentActivities.
     */
    public static boolean tryOpenUrlInNativeApp(
            Application context,
            String url,
            List<String> preferredPackages
    ) {
        if (context == null || url == null || url.trim().isEmpty()) {
            return false;
        }

        Uri uri = Uri.parse(url);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent nonBrowserIntent = new Intent(Intent.ACTION_VIEW, uri);
            nonBrowserIntent.addCategory(Intent.CATEGORY_BROWSABLE);
            nonBrowserIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER
            );
            if (tryStartActivity(context, nonBrowserIntent)) {
                return true;
            }
        }

        if (preferredPackages != null && !preferredPackages.isEmpty()) {
            if (tryOpenUrlInPackages(context, url, preferredPackages)) {
                return true;
            }
        }

        List<String> nonBrowserPackages = findNonBrowserPackages(context, url);
        return tryOpenUrlInPackages(context, url, nonBrowserPackages);
    }

    /**
     * Overload without preferred packages (used by tryOpenInNativeApp and openWebUrl hooks).
     */
    public static boolean tryOpenUrlInNativeApp(Application context, String url) {
        return tryOpenUrlInNativeApp(context, url, null);
    }

    /**
     * Custom search engine hook (only called when the engine is configured to "Default Browser").
     * Respects Quick Search's "Open results in search engine app" setting.
     */
    public static boolean tryOpenCustomSearchInNativeApp(
            Application context,
            String query,
            String url
    ) {
        if (context == null || url == null || !isWebUrl(url)) {
            return false;
        }

        boolean useApps = context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SEARCH_RESULTS_USE_APP, true);
        if (!useApps) {
            return false;
        }

        if (query == null || query.trim().isEmpty()) {
            List<String> nonBrowserPackages = findNonBrowserPackages(context, url);
            if (launchFirstInstalledPackage(context, nonBrowserPackages)) {
                return true;
            }
            return tryOpenUrlInPackages(context, url, nonBrowserPackages);
        }

        return tryOpenUrlInNativeApp(context, url, null);
    }

    private static boolean launchFirstInstalledPackage(
            Application context,
            List<String> packages
    ) {
        if (packages == null || packages.isEmpty()) {
            return false;
        }
        PackageManager pm = context.getPackageManager();
        for (String pkg : packages) {
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            try {
                Intent launchIntent = pm.getLaunchIntentForPackage(pkg);
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (tryStartActivity(context, launchIntent)) {
                        return true;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static boolean tryOpenUrlInPackages(
            Application context,
            String url,
            List<String> packages
    ) {
        if (packages == null || packages.isEmpty()) {
            return false;
        }
        PackageManager pm = context.getPackageManager();
        Uri uri = Uri.parse(url);
        for (String pkg : packages) {
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.setPackage(pkg);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                if (intent.resolveActivity(pm) != null && tryStartActivity(context, intent)) {
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static List<String> findNonBrowserPackages(Application context, String url) {
        PackageManager pm = context.getPackageManager();
        Set<String> browserPackages = queryBrowserPackages(pm);
        String selfPackage = context.getPackageName();

        Intent targetIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        targetIntent.addCategory(Intent.CATEGORY_BROWSABLE);

        List<ResolveInfo> resolved = queryActivities(pm, targetIntent);
        Set<String> result = new LinkedHashSet<>();
        for (ResolveInfo info : resolved) {
            if (info == null || info.activityInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            if (pkg.equals(selfPackage) || browserPackages.contains(pkg)) {
                continue;
            }
            result.add(pkg);
        }
        return new ArrayList<>(result);
    }

    private static Set<String> queryBrowserPackages(PackageManager pm) {
        Set<String> browsers = new HashSet<>();
        Intent browserProbe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"));
        browserProbe.addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> resolved = queryActivities(pm, browserProbe);
        for (ResolveInfo info : resolved) {
            if (info != null && info.activityInfo != null && info.activityInfo.packageName != null) {
                browsers.add(info.activityInfo.packageName);
            }
        }
        return browsers;
    }

    private static List<ResolveInfo> queryActivities(PackageManager pm, Intent intent) {
        try {
            List<ResolveInfo> all = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL);
            if (all != null && !all.isEmpty()) {
                return all;
            }
        } catch (Exception ignored) {
        }
        try {
            List<ResolveInfo> fallback = pm.queryIntentActivities(intent, 0);
            if (fallback != null) {
                return fallback;
            }
        } catch (Exception ignored) {
        }
        return new ArrayList<>();
    }

    private static String resolveEmptyQueryCandidateUrl(String homeUrl, String urlTemplate) {
        if (homeUrl != null && !homeUrl.trim().isEmpty()) {
            return homeUrl.trim();
        }
        if (urlTemplate == null || urlTemplate.trim().isEmpty()) {
            return null;
        }
        try {
            Uri parsed = Uri.parse(urlTemplate.replace("%s", ""));
            String scheme = parsed.getScheme();
            String authority = parsed.getAuthority();
            if (scheme != null && authority != null && !authority.isEmpty()) {
                return scheme + "://" + authority + "/";
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean isWebUrl(String url) {
        try {
            String scheme = Uri.parse(url).getScheme();
            if (scheme == null) {
                return false;
            }
            String lower = scheme.toLowerCase(Locale.ROOT);
            return "http".equals(lower) || "https".equals(lower);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean tryStartActivity(Application context, Intent intent) {
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            return false;
        }
    }
}
