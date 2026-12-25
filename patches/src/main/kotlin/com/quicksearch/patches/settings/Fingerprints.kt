package com.quicksearch.patches.settings

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral

internal object MainActivityOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/tk/quicksearch/app/MainActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

internal object OverlayActivityOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/tk/quicksearch/overlay/OverlayActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

internal object SettingsScreenNavigationListFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;"),
    filters = listOf(
        resourceLiteral(ResourceType.STRING, "settings_appearance_title"),
        resourceLiteral(ResourceType.STRING, "settings_more_options_title"),
    ),
)
