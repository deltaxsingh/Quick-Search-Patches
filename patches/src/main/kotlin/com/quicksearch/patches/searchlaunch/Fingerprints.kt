package com.quicksearch.patches.searchlaunch

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal object SearchEngineEnumFingerprint : Fingerprint(
    name = "<clinit>",
    accessFlags = listOf(AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    strings = listOf(
        "https://www.youtube.com/results?search_query=%s",
        "https://www.reddit.com/search/?q=%s",
        "https://www.amazon.com/s?k=%s",
    ),
)

internal object TryOpenInNativeAppFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = listOf("Landroid/app/Application;", "Ljava/lang/String;"),
    strings = listOf("https://example.com"),
    filters = listOf(
        fieldAccess(smali = "Landroid/os/Build\$VERSION;->SDK_INT:I"),
        literal(30),
        methodCall(smali = "Landroid/content/Intent;->addFlags(I)Landroid/content/Intent;"),
        methodCall(smali = "Landroid/content/pm/PackageManager;->queryIntentActivities(Landroid/content/Intent;I)Ljava/util/List;"),
    ),
)

internal object OpenSearchUrlFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf(
        "Landroid/app/Application;",
        "Ljava/lang/String;",
        "L",
        "Ljava/lang/String;",
        "L",
    ),
    strings = listOf(
        "user_app_preferences",
        "android.intent.action.VIEW",
    ),
    filters = listOf(
        methodCall(smali = "Landroid/content/Context;->getSharedPreferences(Ljava/lang/String;I)Landroid/content/SharedPreferences;"),
        methodCall(smali = "Landroid/content/Intent;->resolveActivity(Landroid/content/pm/PackageManager;)Landroid/content/ComponentName;"),
    ),
)

internal object OpenCustomSearchUrlFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf(
        "Landroid/app/Application;",
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        "L",
    ),
    strings = listOf(
        "android.intent.action.VIEW",
        "android.intent.category.BROWSABLE",
    ),
    filters = listOf(
        opcode(Opcode.INVOKE_STATIC),
        opcode(Opcode.MOVE_RESULT_OBJECT),
        opcode(Opcode.INVOKE_STATIC),
        opcode(Opcode.MOVE_RESULT_OBJECT),
        opcode(Opcode.IF_EQZ),
        opcode(Opcode.INVOKE_STATIC),
        opcode(Opcode.RETURN_VOID),
    ),
)

internal object SearchEngineOpenWebUrlFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf("Landroid/app/Application;", "Ljava/lang/String;"),
    strings = listOf(
        "OpenWebUrl",
        "No activity found to handle URL: ",
    ),
)
