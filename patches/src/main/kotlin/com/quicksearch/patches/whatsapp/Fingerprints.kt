package com.quicksearch.patches.whatsapp

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal object ContactActionProviderClinitFingerprint : Fingerprint(
    name = "<clinit>",
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    strings = listOf(
        "WHATSAPP",
        "com.whatsapp",
        "WHATSAPP_BUSINESS",
        "com.whatsapp.w4b",
        "TELEGRAM",
        "org.telegram.messenger",
    ),
)

internal object OpenWhatsAppChatByNumberFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = listOf("L", "Landroid/app/Application;", "Ljava/lang/String;", "Ljava/lang/String;"),
    strings = listOf(
        "https://wa.me/",
        "WhatsAppActions",
        "Failed to open WhatsApp chat by phone number",
    ),
)

internal object OpenWhatsAppChatDefaultFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.SYNTHETIC),
    returnType = "Z",
    parameters = listOf("I", "L", "Landroid/app/Application;", "Ljava/lang/String;"),
    strings = listOf("com.whatsapp"),
    filters = listOf(
        string("com.whatsapp"),
        opcode(Opcode.INVOKE_STATIC, MatchAfterImmediately()),
    ),
)

internal object FindWhatsAppNumberPillFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    strings = listOf("com.whatsapp"),
    filters = listOf(
        string("com.whatsapp"),
        methodCall(
            parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;"),
            returnType = "Z",
            location = MatchAfterImmediately(),
        ),
        opcode(Opcode.SGET_OBJECT, MatchAfterWithin(4)),
        methodCall(
            parameters = listOf("Landroid/content/Context;"),
            returnType = "Ljava/lang/String;",
            location = MatchAfterImmediately(),
        ),
        methodCall(
            parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;"),
            returnType = "L",
            location = MatchAfterWithin(6),
        ),
        methodCall(
            parameters = listOf("L"),
            returnType = "Z",
            location = MatchAfterWithin(4),
        ),
        literal(1, location = MatchAfterWithin(6)),
        methodCall(
            parameters = listOf("L", "I"),
            returnType = "Ljava/lang/String;",
            location = MatchAfterImmediately(),
        ),
    ),
)

internal object ContactActionsPopupWhatsAppCheckFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("com.whatsapp", "com.whatsapp.w4b"),
    filters = listOf(
        string("com.whatsapp"),
        methodCall(
            parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;"),
            returnType = "Z",
            location = MatchAfterImmediately(),
        ),
    ),
)

internal object WidgetActionWhatsAppChatFingerprint : Fingerprint(
    definingClass = "Lcom/tk/quicksearch/widgets/customButtonsWidget/WidgetActionActivity;",
    returnType = "V",
    strings = listOf(
        "No dataId provided for WhatsApp chat",
        "com.whatsapp",
        "vnd.android.cursor.item/vnd.com.whatsapp.profile",
        "WhatsApp chat intent cannot be resolved",
    ),
)

internal object ContactDataIntentLauncherFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = listOf("Landroid/app/Application;", "Ljava/lang/Long;", "Ljava/lang/String;", "Ljava/lang/String;", "I"),
    strings = listOf(
        "android.intent.action.VIEW",
        "content://com.android.contacts/data/",
    ),
)

internal object LaunchStaticShortcutFingerprint : Fingerprint(
    isStatic = true,
    returnType = "Ljava/lang/String;",
    parameters = listOf("Landroid/content/Context;", "L", "Z"),
    strings = listOf(
        "com.tk.quicksearch.action.LAUNCHER_APPS_SHORTCUT",
        "com.tk.quicksearch.extra.LA_SHORTCUT_PACKAGE",
        "com.tk.quicksearch.extra.LA_SHORTCUT_ID",
    ),
    filters = listOf(
        methodCall(
            smali = "Landroid/content/pm/LauncherApps;->startShortcut(Ljava/lang/String;Ljava/lang/String;Landroid/graphics/Rect;Landroid/os/Bundle;Landroid/os/UserHandle;)V",
        ),
    ),
)

internal object ContactButtonActionClinitFingerprint : Fingerprint(
    name = "<clinit>",
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    strings = listOf(
        "CALL",
        "SMS",
        "WHATSAPP_MESSAGE",
        "WHATSAPP_CALL",
        "WHATSAPP_VIDEO_CALL",
    ),
)

internal object ContactButtonResolverFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "L",
    parameters = listOf("L", "L", "Ljava/lang/String;", "Z"),
    filters = listOf(
        opcode(Opcode.IGET_BOOLEAN),
        opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
        opcode(Opcode.IGET_BOOLEAN, MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
        opcode(Opcode.IGET_OBJECT, MatchAfterImmediately()),
    ),
    custom = { method, _ ->
        method.returnType == method.parameterTypes.firstOrNull()
    },
)

internal object ContactActionHandleMethodFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L", "L", "Z"),
    strings = listOf(
        "smsto:",
        "ContactActionHandler",
        "WhatsApp video call missing dataId",
    ),
)

internal object ConfigDefaultWhatsAppPackageFingerprint : Fingerprint(
    definingClass = "Lcom/quicksearch/extension/config/PatchConfig;",
    name = "getDefaultWhatsAppPackageName",
    returnType = "Ljava/lang/String;",
)

internal object ConfigDefaultAllowUnsyncedFingerprint : Fingerprint(
    definingClass = "Lcom/quicksearch/extension/config/PatchConfig;",
    name = "getDefaultAllowUnsyncedContacts",
    returnType = "Z",
)

internal object ConfigSyncContactActionProviderFingerprint : Fingerprint(
    definingClass = "Lcom/quicksearch/extension/config/PatchConfig;",
    name = "syncContactActionProviderBridge",
    returnType = "V",
    parameters = listOf("Ljava/lang/String;"),
)

internal object ExtensionTryFormatE164BridgeFingerprint : Fingerprint(
    definingClass = "Lcom/quicksearch/extension/whatsapp/WhatsAppClientExtension;",
    name = "tryFormatE164Bridge",
    returnType = "Ljava/lang/String;",
    parameters = listOf("Landroid/app/Application;", "Ljava/lang/String;"),
)
