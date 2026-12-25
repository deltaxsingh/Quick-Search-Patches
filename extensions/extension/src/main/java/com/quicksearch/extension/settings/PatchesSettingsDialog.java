package com.quicksearch.extension.settings;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.quicksearch.extension.config.PatchConfig;
import com.quicksearch.extension.config.PatchDebugLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * In-app "Patches" Settings menu injected into Quick Search's stock Settings screen.
 *
 * Provides runtime configuration for:
 * - Third-party WhatsApp client selection (Wupp, Official WhatsApp, WhatsApp Business, or custom package / app picker)
 * - Allow unsynced contacts toggle across the entire contact list
 * - Redirect WhatsApp app shortcuts toggle
 * - Debug mode toggle + live diagnostic log viewer with Copy, Share, and Clear actions
 */
@SuppressWarnings("unused")
public final class PatchesSettingsDialog {
    private static WeakReference<Context> cachedActionContext = new WeakReference<>(null);
    private static Object cachedActionProxy = null;
    private static volatile Class<?> cachedSettingsCardItemClass = null;
    private static volatile Class<?> cachedFunction0Class = null;
    private static volatile int cachedDefaultMask = 1004;

    private PatchesSettingsDialog() {
    }

    public static void configureCardMetadata(
            Class<?> settingsCardItemClass,
            Class<?> function0Class,
            int defaultMask
    ) {
        cachedSettingsCardItemClass = settingsCardItemClass;
        cachedFunction0Class = function0Class;
        cachedDefaultMask = defaultMask;
    }

    @SuppressWarnings("rawtypes")
    public static void appendPatchesSettingsItem(
            List items,
            Context context,
            Object icon
    ) {
        appendPatchesSettingsItem(
                items,
                context,
                icon,
                cachedSettingsCardItemClass,
                cachedFunction0Class,
                cachedDefaultMask
        );
    }

    /**
     * Appends a native SettingsCardItem ("Patches") into Quick Search's SettingsScreen
     * navigationItems list, reusing Quick Search's own SegmentedGroup row styling.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void appendPatchesSettingsItem(
            List items,
            Context context,
            Object icon,
            Class<?> settingsCardItemClass,
            Class<?> function0Class,
            int defaultMask
    ) {
        if (items == null || context == null || settingsCardItemClass == null || function0Class == null) {
            return;
        }
        PatchConfig.init(context);
        try {
            Object action = getOrCreateOpenAction(context, function0Class);
            String targetPkg = PatchConfig.getWhatsAppPackageName(context);
            String desc = "WhatsApp client (" + shortClientLabel(targetPkg) + "), contact sync & debug logs";

            Object cardItem = constructSettingsCardItem(
                    settingsCardItemClass,
                    function0Class,
                    "Patches",
                    desc,
                    icon,
                    action,
                    defaultMask
            );
            if (cardItem != null) {
                items.add(cardItem);
            }
        } catch (Throwable t) {
            PatchDebugLog.log(context, "SettingsUI", "Failed to add Patches row: " + t);
        }
    }

    private static Object constructSettingsCardItem(
            Class<?> cardClass,
            Class<?> function0Class,
            String title,
            String description,
            Object icon,
            Object action,
            int defaultMask
    ) throws Exception {
        for (Constructor<?> ctor : cardClass.getDeclaredConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length < 4) continue;
            if (params[0] != String.class || params[1] != String.class) continue;
            if (params[params.length - 1] != int.class) continue;
            if (params[params.length - 2] != function0Class) continue;

            Object[] args = new Object[params.length];
            args[0] = title;
            args[1] = description;
            if (icon != null && params[2].isInstance(icon)) {
                args[2] = icon;
            }
            for (int i = 3; i < params.length - 2; i++) {
                args[i] = defaultPrimitiveOrNull(params[i]);
            }
            args[params.length - 2] = action;
            args[params.length - 1] = defaultMask;
            ctor.setAccessible(true);
            return ctor.newInstance(args);
        }
        return null;
    }

    private static Object defaultPrimitiveOrNull(Class<?> type) {
        if (type == boolean.class) return Boolean.FALSE;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }

    private static synchronized Object getOrCreateOpenAction(Context context, Class<?> function0Class) {
        Context cached = cachedActionContext.get();
        if (cached == context && cachedActionProxy != null && function0Class.isInstance(cachedActionProxy)) {
            return cachedActionProxy;
        }
        final WeakReference<Context> ctxRef = new WeakReference<>(context);
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                String name = method.getName();
                if ("equals".equals(name) && args != null && args.length == 1) {
                    return proxy == args[0];
                }
                if ("hashCode".equals(name)) {
                    return System.identityHashCode(proxy);
                }
                if ("toString".equals(name)) {
                    return "PatchesSettingsOpenAction";
                }
                Context c = ctxRef.get();
                if (c != null) {
                    show(c);
                }
                return null;
            }
        };
        Object proxy = Proxy.newProxyInstance(
                function0Class.getClassLoader(),
                new Class<?>[]{function0Class},
                handler
        );
        cachedActionContext = new WeakReference<>(context);
        cachedActionProxy = proxy;
        return proxy;
    }

    public static void show(final Context context) {
        if (context == null) {
            return;
        }
        PatchConfig.init(context);

        final boolean isDark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        final int dialogTheme = isDark
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

        final int bgCard = isDark ? Color.parseColor("#1E2026") : Color.parseColor("#F3F4F6");
        final int textPrimary = isDark ? Color.parseColor("#F1F3F5") : Color.parseColor("#111318");
        final int textSecondary = isDark ? Color.parseColor("#A5AAB5") : Color.parseColor("#525866");
        final int accentColor = isDark ? Color.parseColor("#8AB4F8") : Color.parseColor("#1A73E8");
        final int okColor = isDark ? Color.parseColor("#81C995") : Color.parseColor("#188038");
        final int warnColor = isDark ? Color.parseColor("#F28B82") : Color.parseColor("#D93025");
        final int logBg = isDark ? Color.parseColor("#111317") : Color.parseColor("#EAECEF");

        final float density = context.getResources().getDisplayMetrics().density;
        final int pad16 = Math.round(16 * density);
        final int pad12 = Math.round(12 * density);
        final int pad8 = Math.round(8 * density);

        ScrollView scrollView = new ScrollView(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad16, pad12, pad16, pad12);
        scrollView.addView(root);

        // --- Section 1: WhatsApp Client ---
        root.addView(createSectionHeader(context, "WhatsApp Client", accentColor, pad8));
        LinearLayout waCard = createCard(context, bgCard, pad12);
        root.addView(waCard);

        final TextView statusView = new TextView(context);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        statusView.setPadding(0, 0, 0, pad8);
        waCard.addView(statusView);

        final RadioGroup radioGroup = new RadioGroup(context);
        radioGroup.setOrientation(RadioGroup.VERTICAL);
        final RadioButton rbWupp = createRadio(context, "Wupp (" + PatchConfig.WUPP_PACKAGE + ")", textPrimary);
        final RadioButton rbOfficial = createRadio(context, "Official WhatsApp (" + PatchConfig.OFFICIAL_WHATSAPP_PACKAGE + ")", textPrimary);
        final RadioButton rbBusiness = createRadio(context, "WhatsApp Business (" + PatchConfig.WHATSAPP_BUSINESS_PACKAGE + ")", textPrimary);
        final RadioButton rbCustom = createRadio(context, "Custom package name", textPrimary);
        radioGroup.addView(rbWupp);
        radioGroup.addView(rbOfficial);
        radioGroup.addView(rbBusiness);
        radioGroup.addView(rbCustom);
        waCard.addView(radioGroup);

        final LinearLayout customRow = new LinearLayout(context);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        customRow.setPadding(0, pad8, 0, 0);

        final EditText customInput = new EditText(context);
        customInput.setHint("com.example.whatsapp");
        customInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        customInput.setSingleLine(true);
        customInput.setTextColor(textPrimary);
        customInput.setHintTextColor(textSecondary);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        customRow.addView(customInput, inputLp);

        Button applyBtn = new Button(context);
        applyBtn.setText("Apply");
        customRow.addView(applyBtn);
        waCard.addView(customRow);

        Button pickInstalledBtn = new Button(context);
        pickInstalledBtn.setText("Pick from installed apps...");
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickLp.topMargin = pad8;
        waCard.addView(pickInstalledBtn, pickLp);

        final TextView logPreview = new TextView(context);

        final Runnable refreshStatus = new Runnable() {
            @Override
            public void run() {
                String pkg = PatchConfig.getWhatsAppPackageName(context);
                PackageManager pm = context.getPackageManager();
                boolean installed = isPackageInstalled(pm, pkg);
                boolean handlesWaMe = resolvesUri(pm, "https://wa.me/15551234567", pkg);
                boolean handlesScheme = resolvesUri(pm, "whatsapp://send?phone=15551234567", pkg);

                StringBuilder status = new StringBuilder();
                status.append("Active: ").append(pkg).append("\n");
                status.append(installed ? "Status: Installed" : "Status: NOT installed");
                if (installed) {
                    status.append(" | wa.me: ").append(handlesWaMe ? "OK" : "No");
                    status.append(" | whatsapp://: ").append(handlesScheme ? "OK" : "No");
                }
                statusView.setText(status.toString());
                statusView.setTextColor(installed && (handlesWaMe || handlesScheme) ? okColor : warnColor);
                logPreview.setText(PatchDebugLog.getLogsWithDiagnostics(context));
            }
        };

        String initialPkg = PatchConfig.getWhatsAppPackageName(context);
        customInput.setText(initialPkg);
        if (PatchConfig.WUPP_PACKAGE.equals(initialPkg)) {
            rbWupp.setChecked(true);
            customRow.setVisibility(View.GONE);
        } else if (PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(initialPkg)) {
            rbOfficial.setChecked(true);
            customRow.setVisibility(View.GONE);
        } else if (PatchConfig.WHATSAPP_BUSINESS_PACKAGE.equals(initialPkg)) {
            rbBusiness.setChecked(true);
            customRow.setVisibility(View.GONE);
        } else {
            rbCustom.setChecked(true);
            customRow.setVisibility(View.VISIBLE);
        }

        radioGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId == rbWupp.getId()) {
                    customRow.setVisibility(View.GONE);
                    customInput.setText(PatchConfig.WUPP_PACKAGE);
                    PatchConfig.setWhatsAppPackageName(context, PatchConfig.WUPP_PACKAGE);
                    refreshStatus.run();
                } else if (checkedId == rbOfficial.getId()) {
                    customRow.setVisibility(View.GONE);
                    customInput.setText(PatchConfig.OFFICIAL_WHATSAPP_PACKAGE);
                    PatchConfig.setWhatsAppPackageName(context, PatchConfig.OFFICIAL_WHATSAPP_PACKAGE);
                    refreshStatus.run();
                } else if (checkedId == rbBusiness.getId()) {
                    customRow.setVisibility(View.GONE);
                    customInput.setText(PatchConfig.WHATSAPP_BUSINESS_PACKAGE);
                    PatchConfig.setWhatsAppPackageName(context, PatchConfig.WHATSAPP_BUSINESS_PACKAGE);
                    refreshStatus.run();
                } else if (checkedId == rbCustom.getId()) {
                    customRow.setVisibility(View.VISIBLE);
                }
            }
        });

        applyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String entered = customInput.getText().toString().trim();
                if (entered.isEmpty() || !entered.contains(".")) {
                    Toast.makeText(context, "Enter a valid Android package name", Toast.LENGTH_SHORT).show();
                    return;
                }
                PatchConfig.setWhatsAppPackageName(context, entered);
                refreshStatus.run();
                Toast.makeText(context, "WhatsApp client set to " + entered, Toast.LENGTH_SHORT).show();
            }
        });

        pickInstalledBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showInstalledAppPicker(context, dialogTheme, new OnPackageSelectedListener() {
                    @Override
                    public void onSelected(String pkg) {
                        customInput.setText(pkg);
                        if (PatchConfig.WUPP_PACKAGE.equals(pkg)) {
                            rbWupp.setChecked(true);
                        } else if (PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(pkg)) {
                            rbOfficial.setChecked(true);
                        } else if (PatchConfig.WHATSAPP_BUSINESS_PACKAGE.equals(pkg)) {
                            rbBusiness.setChecked(true);
                        } else {
                            rbCustom.setChecked(true);
                            customRow.setVisibility(View.VISIBLE);
                        }
                        PatchConfig.setWhatsAppPackageName(context, pkg);
                        refreshStatus.run();
                    }
                });
            }
        });

        // --- Section 2: Contact Sync & Shortcuts ---
        root.addView(createSectionHeader(context, "Contacts & Shortcuts", accentColor, pad12));
        LinearLayout contactCard = createCard(context, bgCard, pad12);
        root.addView(contactCard);

        contactCard.addView(createToggleRow(
                context,
                "Allow unsynced contacts",
                "Show WhatsApp shortcuts across your entire contact list even without official WhatsApp contact sync rows.",
                PatchConfig.isAllowUnsyncedContactsEnabled(context),
                textPrimary,
                textSecondary,
                pad8,
                new OnToggleListener() {
                    @Override
                    public void onChanged(boolean checked) {
                        PatchConfig.setAllowUnsyncedContactsEnabled(context, checked);
                        refreshStatus.run();
                    }
                }
        ));

        contactCard.addView(createToggleRow(
                context,
                "Redirect WhatsApp app shortcuts",
                "Intercept official WhatsApp dynamic conversation shortcuts in search results and open them in your selected client.",
                PatchConfig.isRedirectWhatsAppShortcutsEnabled(context),
                textPrimary,
                textSecondary,
                pad8,
                new OnToggleListener() {
                    @Override
                    public void onChanged(boolean checked) {
                        PatchConfig.setRedirectWhatsAppShortcutsEnabled(context, checked);
                        refreshStatus.run();
                    }
                }
        ));

        // --- Section 3: Debug Mode & Logs ---
        root.addView(createSectionHeader(context, "Debug Mode & Logs", accentColor, pad12));
        LinearLayout debugCard = createCard(context, bgCard, pad12);
        root.addView(debugCard);

        debugCard.addView(createToggleRow(
                context,
                "Enable debug mode",
                "Record detailed logs for every WhatsApp contact/shortcut click and search engine launch.",
                PatchConfig.isDebugModeEnabled(context),
                textPrimary,
                textSecondary,
                pad8,
                new OnToggleListener() {
                    @Override
                    public void onChanged(boolean checked) {
                        PatchConfig.setDebugModeEnabled(context, checked);
                        refreshStatus.run();
                    }
                }
        ));

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, pad8, 0, pad8);

        Button copyBtn = new Button(context);
        copyBtn.setText("Copy logs");
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String report = PatchDebugLog.getLogsWithDiagnostics(context);
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Quick Search Patch Logs", report));
                    Toast.makeText(context, "Debug logs copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            }
        });

        Button shareBtn = new Button(context);
        shareBtn.setText("Share");
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String report = PatchDebugLog.getLogsWithDiagnostics(context);
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_SUBJECT, "Quick Search Patches Debug Logs");
                share.putExtra(Intent.EXTRA_TEXT, report);
                share.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(Intent.createChooser(share, "Share debug logs"));
                } catch (Throwable ignored) {
                }
            }
        });

        Button clearBtn = new Button(context);
        clearBtn.setText("Clear");
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PatchDebugLog.clear(context);
                refreshStatus.run();
                Toast.makeText(context, "Debug logs cleared", Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(copyBtn, btnLp);
        btnRow.addView(shareBtn, btnLp);
        btnRow.addView(clearBtn, btnLp);
        debugCard.addView(btnRow);

        ScrollView logScroll = new ScrollView(context);
        LinearLayout.LayoutParams logScrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(200 * density)
        );
        GradientDrawable logBgDrawable = new GradientDrawable();
        logBgDrawable.setColor(logBg);
        logBgDrawable.setCornerRadius(8 * density);
        logScroll.setBackground(logBgDrawable);
        logScroll.setPadding(pad8, pad8, pad8, pad8);

        logPreview.setTypeface(Typeface.MONOSPACE);
        logPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        logPreview.setTextColor(textPrimary);
        logPreview.setTextIsSelectable(true);
        logScroll.addView(logPreview);
        debugCard.addView(logScroll, logScrollLp);

        TextView noteView = new TextView(context);
        noteView.setText("Tip: After changing WhatsApp client or unsynced-contacts, reopen Quick Search if contact badges are cached.");
        noteView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        noteView.setTextColor(textSecondary);
        noteView.setPadding(0, pad12, 0, 0);
        root.addView(noteView);

        refreshStatus.run();

        new AlertDialog.Builder(context, dialogTheme)
                .setTitle("Morphe Patches")
                .setView(scrollView)
                .setPositiveButton("Done", null)
                .show();
    }

    private static void showInstalledAppPicker(
            Context context,
            int dialogTheme,
            final OnPackageSelectedListener listener
    ) {
        PackageManager pm = context.getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        final List<String[]> candidates = new ArrayList<>();
        for (ApplicationInfo info : apps) {
            if (info == null || info.packageName == null) continue;
            if (pm.getLaunchIntentForPackage(info.packageName) == null) continue;
            CharSequence labelCs = pm.getApplicationLabel(info);
            String label = labelCs != null ? labelCs.toString() : info.packageName;
            boolean likelyWhatsApp = resolvesUri(pm, "https://wa.me/15551234567", info.packageName)
                    || resolvesUri(pm, "whatsapp://send?phone=15551234567", info.packageName)
                    || info.packageName.toLowerCase().contains("wupp")
                    || info.packageName.toLowerCase().contains("whats");
            candidates.add(new String[]{label, info.packageName, likelyWhatsApp ? "0" : "1"});
        }
        Collections.sort(candidates, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                int p = a[2].compareTo(b[2]);
                if (p != 0) return p;
                return a[0].compareToIgnoreCase(b[0]);
            }
        });

        final CharSequence[] labels = new CharSequence[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            String[] entry = candidates.get(i);
            String prefix = "0".equals(entry[2]) ? "★ " : "";
            labels[i] = prefix + entry[0] + "\n" + entry[1];
        }

        new AlertDialog.Builder(context, dialogTheme)
                .setTitle("Select WhatsApp Client")
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (which >= 0 && which < candidates.size()) {
                            listener.onSelected(candidates.get(which)[1]);
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static TextView createSectionHeader(Context context, String title, int color, int topPad) {
        TextView tv = new TextView(context);
        tv.setText(title);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setPadding(0, topPad, 0, Math.round(6 * context.getResources().getDisplayMetrics().density));
        return tv;
    }

    private static LinearLayout createCard(Context context, int bgColor, int pad) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(14 * context.getResources().getDisplayMetrics().density);
        card.setBackground(bg);
        return card;
    }

    private static RadioButton createRadio(Context context, String text, int textColor) {
        RadioButton rb = new RadioButton(context);
        rb.setId(View.generateViewId());
        rb.setText(text);
        rb.setTextColor(textColor);
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        return rb;
    }

    private static LinearLayout createToggleRow(
            Context context,
            String title,
            String subtitle,
            boolean initialChecked,
            int textPrimary,
            int textSecondary,
            int vPad,
            final OnToggleListener listener
    ) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, vPad, 0, vPad);

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.rightMargin = vPad;

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(textPrimary);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(titleView);

        TextView subView = new TextView(context);
        subView.setText(subtitle);
        subView.setTextColor(textSecondary);
        subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        textCol.addView(subView);

        final Switch sw = new Switch(context);
        sw.setChecked(initialChecked);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                listener.onChanged(isChecked);
            }
        });

        row.addView(textCol, textLp);
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.toggle();
            }
        });
        return row;
    }

    private static String shortClientLabel(String pkg) {
        if (PatchConfig.WUPP_PACKAGE.equals(pkg)) return "Wupp";
        if (PatchConfig.OFFICIAL_WHATSAPP_PACKAGE.equals(pkg)) return "WhatsApp";
        if (PatchConfig.WHATSAPP_BUSINESS_PACKAGE.equals(pkg)) return "WA Business";
        return pkg;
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

    private static boolean resolvesUri(PackageManager pm, String uriString, String pkg) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uriString));
            intent.setPackage(pkg);
            ComponentName cn = intent.resolveActivity(pm);
            return cn != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private interface OnToggleListener {
        void onChanged(boolean checked);
    }

    private interface OnPackageSelectedListener {
        void onSelected(String packageName);
    }
}
