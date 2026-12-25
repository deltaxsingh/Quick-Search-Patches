package com.quicksearch.patches.searchlaunch

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.quicksearch.patches.settings.patchesSettingsBasePatch
import com.quicksearch.patches.shared.Constants.COMPATIBILITY_QUICK_SEARCH

private const val EXTENSION_CLASS =
    "Lcom/quicksearch/extension/searchlaunch/DirectSearchLaunchExtension;"

@Suppress("unused")
val directSearchLaunchPatch = patch(
    name = "Direct launch search engine apps",
    description = "Directly launches installed search engine apps (including patched/alternative apps " +
        "and custom engines set to Default Browser) on both empty and typed queries, while respecting " +
        "the 'Open results in search engine app' setting and long-press browser alternate.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_QUICK_SEARCH)

    dependsOn(patchesSettingsBasePatch)

    extendWith("extensions/extension.mpe")

    execute {
        // 1. Resolve SearchEngine enum fields dynamically from its constructor so the patch stays
        //    resilient to R8 renaming across releases.
        val searchEngineClass = SearchEngineEnumFingerprint.classDef
        val searchEngineType = searchEngineClass.type
        val searchEngineInit = searchEngineClass.methods.firstOrNull { method ->
            method.name == "<init>" &&
                method.parameterTypes.any { it == "Ljava/util/List;" }
        } ?: throw PatchException("Could not find SearchEngine constructor in $searchEngineType")

        val initInsns = searchEngineInit.implementation?.instructions?.toList()
            ?: throw PatchException("SearchEngine constructor has no implementation")

        val stringFields = mutableListOf<FieldReference>()
        var appPackagesField: FieldReference? = null

        for (insn in initInsns) {
            if (insn.opcode == Opcode.IPUT_OBJECT && insn is ReferenceInstruction) {
                val fieldRef = insn.reference as? FieldReference ?: continue
                if (fieldRef.definingClass != searchEngineType) continue
                when (fieldRef.type) {
                    "Ljava/lang/String;" -> stringFields.add(fieldRef)
                    "Ljava/util/List;" -> if (appPackagesField == null) appPackagesField = fieldRef
                }
            }
        }

        if (stringFields.size < 3 || appPackagesField == null) {
            throw PatchException(
                "Unexpected SearchEngine fields in $searchEngineType: " +
                    "strings=${stringFields.size}, appPackages=$appPackagesField",
            )
        }
        // In SearchEngine(urlTemplate, defaultShortcutCode, homeUrl, appPackages, ...):
        val urlTemplateField = stringFields[0]
        val homeUrlField = stringFields[2]

        // 2. Replace tryOpenInNativeApp(Application, String) with our Android 12+ friendly helper
        //    (covers both openSearchUrl fallback and openSearchUrlAlternate long-press).
        val tryOpenInNativeAppMethod = TryOpenInNativeAppFingerprint.method
        val tryOpenInNativeAppRef =
            "${tryOpenInNativeAppMethod.definingClass}->${tryOpenInNativeAppMethod.name}" +
                "(Landroid/app/Application;Ljava/lang/String;)Z"

        tryOpenInNativeAppMethod.addInstructions(
            0,
            """
                invoke-static {p0, p1}, $EXTENSION_CLASS->tryOpenUrlInNativeApp(Landroid/app/Application;Ljava/lang/String;)Z
                move-result t0
                return t0
            """,
        )

        // 3. Hook SearchIntents.openSearchUrl(context, query, searchEngine, amazonDomain, onShowToast):
        //    - Right after allowApp is computed (at the control-flow merge label before nativeLaunch):
        //      when allowApp is true and query is blank, directly launch the installed engine app
        //      (or non-browser handler).
        //    - At the tryOpenInNativeApp(context, searchUrl) call site: pass searchEngine.appPackages
        //      as preferred packages so typed queries prefer the engine's app even when App Links
        //      aren't domain-verified.
        val openSearchUrlMethod = OpenSearchUrlFingerprint.method
        val openSearchInsns = openSearchUrlMethod.implementation?.instructions?.toList()
            ?: throw PatchException("openSearchUrl has no implementation")

        var nativeLaunchLoadIdx = -1
        var allowAppReg = -1
        for (i in openSearchInsns.indices) {
            val insn = openSearchInsns[i]
            if (insn.opcode == Opcode.IGET_OBJECT && insn is ReferenceInstruction && insn is TwoRegisterInstruction) {
                val fieldRef = insn.reference as? FieldReference ?: continue
                if (fieldRef.definingClass == searchEngineType &&
                    fieldRef.type != "Ljava/lang/String;" &&
                    fieldRef.type != "Ljava/util/List;" &&
                    fieldRef.type != "Ljava/lang/Integer;"
                ) {
                    val next = openSearchInsns.getOrNull(i + 1)
                    if (next != null && (next.opcode == Opcode.IF_EQZ || next.opcode == Opcode.IF_NEZ) &&
                        next is OneRegisterInstruction
                    ) {
                        nativeLaunchLoadIdx = i
                        allowAppReg = next.registerA
                        break
                    }
                }
            }
        }
        if (nativeLaunchLoadIdx == -1 || allowAppReg == -1) {
            throw PatchException("Could not locate allowApp / nativeLaunch point in openSearchUrl")
        }

        var tryOpenCallIdx = -1
        var tryOpenContextReg = -1
        var tryOpenUrlReg = -1
        for (i in openSearchInsns.indices) {
            val insn = openSearchInsns[i]
            if (insn.opcode == Opcode.INVOKE_STATIC && insn is ReferenceInstruction && insn is FiveRegisterInstruction) {
                val ref = insn.reference as? MethodReference ?: continue
                val sig = "${ref.definingClass}->${ref.name}(${ref.parameterTypes.joinToString("")})${ref.returnType}"
                if (sig == tryOpenInNativeAppRef) {
                    tryOpenCallIdx = i
                    tryOpenContextReg = insn.registerC
                    tryOpenUrlReg = insn.registerD
                    break
                }
            }
        }
        if (tryOpenCallIdx == -1) {
            throw PatchException("Could not locate tryOpenInNativeApp call inside openSearchUrl")
        }

        val tryOpenMoveInsn = openSearchInsns.getOrNull(tryOpenCallIdx + 1)
        if (tryOpenMoveInsn == null || tryOpenMoveInsn.opcode != Opcode.MOVE_RESULT) {
            throw PatchException("Expected move-result after tryOpenInNativeApp call in openSearchUrl")
        }

        // Apply edits from higher index to lower index so earlier indices stay valid.
        openSearchUrlMethod.addInstructionsAtControlFlowLabel(
            tryOpenCallIdx,
            """
                iget-object t0, p2, $searchEngineType->${appPackagesField.name}:Ljava/util/List;
                invoke-static {v$tryOpenContextReg, v$tryOpenUrlReg, t0}, $EXTENSION_CLASS->tryOpenUrlInNativeApp(Landroid/app/Application;Ljava/lang/String;Ljava/util/List;)Z
            """,
        )
        openSearchUrlMethod.removeInstruction(tryOpenCallIdx + 2)

        val skipEmptyLaunchTarget = openSearchUrlMethod.getInstruction(nativeLaunchLoadIdx)
        openSearchUrlMethod.addInstructionsAtControlFlowLabel(
            nativeLaunchLoadIdx,
            """
                if-eqz v$allowAppReg, :skip_empty_launch
                iget-object t0, p2, $searchEngineType->${appPackagesField.name}:Ljava/util/List;
                iget-object t1, p2, $searchEngineType->${homeUrlField.name}:Ljava/lang/String;
                iget-object t2, p2, $searchEngineType->${urlTemplateField.name}:Ljava/lang/String;
                invoke-static {p0, p1, t0, t1, t2}, $EXTENSION_CLASS->tryLaunchEmptyQuery(Landroid/app/Application;Ljava/lang/String;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;)Z
                move-result t0
                if-eqz t0, :skip_empty_launch
                return-void
            """,
            ExternalLabel("skip_empty_launch", skipEmptyLaunchTarget),
        )

        // 4. Hook SearchEngineIntents.openWebUrl(Application, String) so web-backed native engines
        //    (ChatGPT, Spotify, Google Photos, You.com, Startpage) also prefer package-targeted
        //    native app intents for typed queries before falling back to untargeted ACTION_VIEW.
        val openWebUrlMethod = SearchEngineOpenWebUrlFingerprint.method
        val openWebUrlFirst = openWebUrlMethod.getInstruction(0)
        openWebUrlMethod.addInstructions(
            0,
            """
                invoke-static {p0, p1}, $EXTENSION_CLASS->tryOpenUrlInNativeApp(Landroid/app/Application;Ljava/lang/String;)Z
                move-result t0
                if-eqz t0, :continue_open_web_url
                return-void
            """,
            ExternalLabel("continue_open_web_url", openWebUrlFirst),
        )

        // 5. Hook SearchIntents.openCustomSearchUrl(context, query, urlTemplate, browserPackage, onShowToast)
        //    so custom engines configured to "Default Browser" also direct-launch matching native apps
        //    (empty query -> launcher intent, typed query -> package-targeted ACTION_VIEW) when
        //    "Open results in search engine app" is enabled.
        val openCustomMethod = OpenCustomSearchUrlFingerprint.method
        val customInsns = openCustomMethod.implementation?.instructions?.toList()
            ?: throw PatchException("openCustomSearchUrl has no implementation")

        val buildCustomUrlRef = (customInsns[0] as? ReferenceInstruction)?.reference as? MethodReference
            ?: throw PatchException("Could not resolve buildCustomSearchUrl in openCustomSearchUrl")
        val resolveCustomBrowserRef = (customInsns[2] as? ReferenceInstruction)?.reference as? MethodReference
            ?: throw PatchException("Could not resolve resolveCustomEngineBrowser in openCustomSearchUrl")
        val normalizeUrlRef = (customInsns[7] as? ReferenceInstruction)?.reference as? MethodReference
            ?: throw PatchException("Could not resolve normalizeToBrowsableUrl in openCustomSearchUrl")

        val buildCustomUrlSig =
            "${buildCustomUrlRef.definingClass}->${buildCustomUrlRef.name}(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"
        val resolveCustomBrowserSig =
            "${resolveCustomBrowserRef.definingClass}->${resolveCustomBrowserRef.name}(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"
        val normalizeUrlSig =
            "${normalizeUrlRef.definingClass}->${normalizeUrlRef.name}(Ljava/lang/String;)Ljava/lang/String;"

        val customFirst = openCustomMethod.getInstruction(0)
        openCustomMethod.addInstructions(
            0,
            """
                invoke-static {p0, p2, p3}, $resolveCustomBrowserSig
                move-result-object t0
                if-nez t0, :continue_custom_search
                invoke-static {p1, p2}, $buildCustomUrlSig
                move-result-object t0
                invoke-static {t0}, $normalizeUrlSig
                move-result-object t1
                if-eqz t1, :use_raw_custom_url
                move-object t0, t1
                :use_raw_custom_url
                invoke-static {p0, p1, t0}, $EXTENSION_CLASS->tryOpenCustomSearchInNativeApp(Landroid/app/Application;Ljava/lang/String;Ljava/lang/String;)Z
                move-result t0
                if-eqz t0, :continue_custom_search
                return-void
            """,
            ExternalLabel("continue_custom_search", customFirst),
        )
    }
}
