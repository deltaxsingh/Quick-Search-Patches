package com.quicksearch.patches.whatsapp

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.returnEarly
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.quicksearch.patches.settings.patchesSettingsBasePatch
import com.quicksearch.patches.shared.Constants.COMPATIBILITY_QUICK_SEARCH

private const val CONFIG_CLASS = "Lcom/quicksearch/extension/config/PatchConfig;"
private const val EXTENSION_CLASS = "Lcom/quicksearch/extension/whatsapp/WhatsAppClientExtension;"
private const val OFFICIAL_WHATSAPP_PACKAGE = "com.whatsapp"

@Suppress("unused")
val redirectWhatsAppClientPatch = patch(
    name = "Redirect WhatsApp to third-party client",
    description = "Redirects Quick Search's WhatsApp contact shortcuts, contact data intents, " +
        "typed phone-number pill, and WhatsApp app shortcuts to a third-party WhatsApp client " +
        "(default: Wupp) with automatic E.164 normalization and live runtime configuration in " +
        "Settings -> Patches.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_QUICK_SEARCH)

    dependsOn(patchesSettingsBasePatch)

    extendWith("extensions/extension.mpe")

    val whatsappPackageName by stringOption(
        key = "whatsappPackageName",
        default = "com.wupp.app",
        values = mapOf(
            "Wupp" to "com.wupp.app",
        ),
        title = "Default WhatsApp client package name",
        description = "Default package name of the third-party WhatsApp client (can also be changed live in Settings -> Patches).",
        required = true,
    )

    val allowUnsyncedContacts by booleanOption(
        key = "allowUnsyncedContacts",
        default = true,
        title = "Allow unsynced contacts by default",
        description = "Default value for enabling WhatsApp shortcuts across all contacts with a phone number (can also be toggled live in Settings -> Patches).",
        required = true,
    )

    execute {
        val defaultTargetPackage = whatsappPackageName!!.trim()
        if (defaultTargetPackage.isEmpty() || !defaultTargetPackage.contains('.')) {
            throw PatchException("Invalid WhatsApp client package name: '$defaultTargetPackage'")
        }

        // 1. Bake patch-time defaults into PatchConfig (can be overridden live in Settings -> Patches).
        ConfigDefaultWhatsAppPackageFingerprint.method.returnEarly(defaultTargetPackage)
        ConfigDefaultAllowUnsyncedFingerprint.method.returnEarly(allowUnsyncedContacts == true)

        // 2. Make ContactActionProvider.WHATSAPP.packageName dynamically driven by PatchConfig:
        //    - Replace initial "com.whatsapp" in ContactActionProvider.<clinit> with PatchConfig.getWhatsAppPackageName().
        //    - Remove FINAL from ContactActionProvider.packageName and wire PatchConfig.syncContactActionProviderBridge
        //      so changing the client in Settings -> Patches updates ContactActionProvider.WHATSAPP in memory immediately.
        patchContactActionProviderDynamic()

        // 3. Replace "com.whatsapp" in WhatsAppActions.openWhatsAppChat$default with live PatchConfig lookup.
        replaceExactConstStringWithDynamicPackage(
            method = OpenWhatsAppChatDefaultFingerprint.method,
            target = OFFICIAL_WHATSAPP_PACKAGE,
        )

        // 4. Replace "com.whatsapp" in ContactActionsPopup installed check (leaving com.whatsapp.w4b intact).
        val popupCheckIndex = ContactActionsPopupWhatsAppCheckFingerprint.instructionMatches.first().index
        val popupCheckInsn = ContactActionsPopupWhatsAppCheckFingerprint.method.getInstruction(popupCheckIndex)
        if (popupCheckInsn !is OneRegisterInstruction) {
            throw PatchException("Unexpected instruction at ContactActionsPopup WhatsApp check")
        }
        replaceConstStringAtIndexWithDynamicPackage(
            method = ContactActionsPopupWhatsAppCheckFingerprint.method,
            index = popupCheckIndex,
            destReg = popupCheckInsn.registerA,
        )

        // 5. Patch SearchQuickActionPills.findWhatsAppNumber (typed phone-number pill):
        //    - Replace "com.whatsapp" with live PatchConfig.getWhatsAppPackageName().
        //    - Extract Quick Search's bundled libphonenumber references into tryFormatE164Bridge.
        val pillMatches = FindWhatsAppNumberPillFingerprint.instructionMatches
        val pillMethod = FindWhatsAppNumberPillFingerprint.method

        val pillConstStringInsn = pillMethod.getInstruction(pillMatches[0].index) as OneRegisterInstruction
        val phoneUtilField = pillMatches[2].fieldReference
        val resolveRegionMethod = pillMatches[3].methodReference
        val parseMethod = pillMatches[4].methodReference
        val isValidMethod = pillMatches[5].methodReference
        val formatMethod = pillMatches[7].methodReference

        replaceConstStringAtIndexWithDynamicPackage(
            method = pillMethod,
            index = pillMatches[0].index,
            destReg = pillConstStringInsn.registerA,
        )

        val phoneUtilFieldRef = "${phoneUtilField.definingClass}->${phoneUtilField.name}:${phoneUtilField.type}"
        val resolveRegionRef = formatMethodSignature(resolveRegionMethod)
        val parseRef = formatMethodSignature(parseMethod)
        val isValidRef = formatMethodSignature(isValidMethod)
        val formatRef = formatMethodSignature(formatMethod)

        ExtensionTryFormatE164BridgeFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, $resolveRegionRef
                move-result-object t0
                sget-object t1, $phoneUtilFieldRef
                invoke-virtual {t1, p1, t0}, $parseRef
                move-result-object t0
                invoke-virtual {t1, t0}, $isValidRef
                move-result t2
                if-eqz t2, :invalid_number
                const/4 t2, 0x1
                invoke-virtual {t1, t0, t2}, $formatRef
                move-result-object t0
                return-object t0
                :invalid_number
                const/4 t0, 0x0
                return-object t0
            """,
        )

        // 6. Hook WhatsAppActions.openWhatsAppChat(onShowToast, context, phoneNumber, packageName):
        //    Delegates third-party WhatsApp chat launches to WhatsAppClientExtension (with E.164
        //    normalization, wa.me + whatsapp://send fallback, and full Debug Mode logging),
        //    falling through cleanly when WhatsApp Business or official WhatsApp is selected.
        val openChatMethod = OpenWhatsAppChatByNumberFingerprint.method
        val openChatSig = formatMethodSignature(openChatMethod)
        val openChatFirst = openChatMethod.getInstruction(0)
        openChatMethod.addInstructions(
            0,
            """
                invoke-static {p1, p2, p3}, $EXTENSION_CLASS->tryOpenThirdPartyWhatsAppChat(Landroid/app/Application;Ljava/lang/String;Ljava/lang/String;)Z
                move-result t0
                if-eqz t0, :continue_stock_chat
                const/4 t0, 0x1
                return t0
            """,
            ExternalLabel("continue_stock_chat", openChatFirst),
        )

        // 7. Hook ContactDataIntentLauncher.launchContactDataIntent(context, dataId, pkg, mime, flags):
        //    Logs every contact data intent in Debug Mode and intercepts WhatsApp chat profile intents
        //    (`vnd.android.cursor.item/vnd.com.whatsapp.profile`), leaving calls untouched.
        val contactDataMethod = ContactDataIntentLauncherFingerprint.method
        val contactDataFirst = contactDataMethod.getInstruction(0)
        contactDataMethod.addInstructions(
            0,
            """
                invoke-static {p0, p1, p2, p3, p4}, $EXTENSION_CLASS->tryInterceptContactDataIntent(Landroid/app/Application;Ljava/lang/Long;Ljava/lang/String;Ljava/lang/String;I)Z
                move-result t0
                if-eqz t0, :continue_contact_data
                const/4 t0, 0x1
                return t0
            """,
            ExternalLabel("continue_contact_data", contactDataFirst),
        )

        // 8. Hook ShortcutLaunch.launchStaticShortcut right before LauncherApps.startShortcut(...)
        //    so official WhatsApp dynamic conversation shortcuts in search results are logged and
        //    redirected directly to the configured third-party client when enabled.
        patchLauncherAppsShortcutRedirect()

        // 9. Hook WidgetActionActivity.o WhatsAppMessage branch to use live openWhatsAppChat.
        patchWidgetWhatsAppChat(openChatSig)

        // 10. Capture ContactInfo.contactMethods field before mutating ContactButtonResolver, then
        //     hook ContactButtonResolver.resolveForContact so toggling "Allow unsynced contacts"
        //     in Settings -> Patches takes effect immediately at runtime across all contacts.
        val contactMethodsField = ContactButtonResolverFingerprint.instructionMatches[4].fieldReference
        patchRuntimeAllowUnsyncedContacts()

        // 11. Add Debug Mode logging on ContactActionHandler.performContactButton so every contact
        //     button tap logs requested vs. resolved action (including SMS/Call fallbacks) and
        //     available contactMethods without spamming logs during UI rendering.
        patchPerformContactButtonLogging(contactMethodsField)

        // 12. Add lightweight Debug Mode logging on ContactActionHandler.handleContactMethod.
        val handleMethod = ContactActionHandleMethodFingerprint.method
        handleMethod.addInstructions(
            0,
            """
                invoke-virtual {p2}, Ljava/lang/Object;->toString()Ljava/lang/String;
                move-result-object t0
                const-string t1, "ContactActionHandler.handleContactMethod"
                invoke-static {t1, t0}, $EXTENSION_CLASS->logContactAction(Ljava/lang/String;Ljava/lang/String;)V
            """,
        )
    }
}

private fun patchContactActionProviderDynamic() {
    val clinit = ContactActionProviderClinitFingerprint.method
    val providerType = ContactActionProviderClinitFingerprint.classDef.type
    val insns = clinit.implementation?.instructions?.toList()
        ?: throw PatchException("ContactActionProvider.<clinit> has no implementation")

    // Locate `const-string vX, "com.whatsapp"` and the subsequent `sput-object vEnum, LProvider;->WHATSAPP`
    var constIdx = -1
    var constReg = -1
    var whatsAppEnumField: FieldReference? = null

    for (i in insns.indices) {
        val insn = insns[i]
        if ((insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
            insn is ReferenceInstruction && insn is OneRegisterInstruction
        ) {
            if ((insn.reference as? StringReference)?.string == OFFICIAL_WHATSAPP_PACKAGE) {
                constIdx = i
                constReg = insn.registerA
                for (j in (i + 1)..(i + 6).coerceAtMost(insns.size - 1)) {
                    val next = insns[j]
                    if (next.opcode == Opcode.SPUT_OBJECT && next is ReferenceInstruction) {
                        val fRef = next.reference as? FieldReference
                        if (fRef != null && fRef.definingClass == providerType && fRef.type == providerType) {
                            whatsAppEnumField = fRef
                            break
                        }
                    }
                }
                break
            }
        }
    }

    if (constIdx == -1 || whatsAppEnumField == null) {
        throw PatchException("Could not locate WHATSAPP enum entry in $providerType.<clinit>")
    }

    replaceConstStringAtIndexWithDynamicPackage(clinit, constIdx, constReg)

    // Find the single String instance field (`packageName`) on ContactActionProvider and make it non-final.
    val mutableProviderClass = mutableClassDefBy(providerType)
    val packageNameField = mutableProviderClass.instanceFields.firstOrNull {
        it.type == "Ljava/lang/String;"
    } ?: throw PatchException("Could not find packageName field on $providerType")

    packageNameField.accessFlags = packageNameField.accessFlags and AccessFlags.FINAL.value.inv()

    // Wire PatchConfig.syncContactActionProviderBridge(String) to update WHATSAPP.packageName live.
    ConfigSyncContactActionProviderFingerprint.method.addInstructions(
        0,
        """
            sget-object t0, $providerType->${whatsAppEnumField.name}:$providerType
            if-eqz t0, :skip_sync_provider
            iput-object p0, t0, $providerType->${packageNameField.name}:Ljava/lang/String;
            :skip_sync_provider
            return-void
        """,
    )
}

private fun patchLauncherAppsShortcutRedirect() {
    val method = LaunchStaticShortcutFingerprint.method
    val startShortcutMatch = LaunchStaticShortcutFingerprint.instructionMatches.first()
    val startShortcutIdx = startShortcutMatch.index
    val startShortcutInsn = method.getInstruction(startShortcutIdx)
    if (startShortcutInsn !is RegisterRangeInstruction) {
        throw PatchException("Expected invoke-virtual/range for LauncherApps.startShortcut")
    }

    // Parameter order of LauncherApps.startShortcut(packageName, shortcutId, sourceBounds, opts, userHandle):
    //   startRegister + 0 = launcherApps
    //   startRegister + 1 = targetPackage
    //   startRegister + 2 = shortcutId
    val targetPkgReg = startShortcutInsn.startRegister + 1
    val shortcutIdReg = startShortcutInsn.startRegister + 2

    // Resolve StaticShortcut.shortLabel (4th String field) and longLabel (5th String field) dynamically.
    val shortcutType = method.parameterTypes[1].toString()
    val shortcutClass = classDefBy(shortcutType)
    val stringFields = shortcutClass.instanceFields.filter { it.type == "Ljava/lang/String;" }.toList()
    if (stringFields.size < 5) {
        throw PatchException("Expected >= 5 String fields on StaticShortcut ($shortcutType), found ${stringFields.size}")
    }
    val shortLabelField = stringFields[3]
    val longLabelField = stringFields[4]

    val continueTarget = method.getInstruction(startShortcutIdx)
    method.addInstructionsAtControlFlowLabel(
        startShortcutIdx,
        """
            iget-object t0, p1, $shortcutType->${shortLabelField.name}:Ljava/lang/String;
            iget-object t1, p1, $shortcutType->${longLabelField.name}:Ljava/lang/String;
            invoke-static {p0, v$targetPkgReg, v$shortcutIdReg, t0, t1}, $EXTENSION_CLASS->tryInterceptLauncherShortcut(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z
            move-result t0
            if-eqz t0, :continue_start_shortcut
            const/4 t0, 0x0
            return-object t0
        """,
        ExternalLabel("continue_start_shortcut", continueTarget),
    )
}

private fun patchRuntimeAllowUnsyncedContacts() {
    val enumClinit = ContactButtonActionClinitFingerprint.method
    val enumType = ContactButtonActionClinitFingerprint.classDef.type
    val enumInsns = enumClinit.implementation?.instructions?.toList()
        ?: throw PatchException("ContactButtonAction.<clinit> has no implementation")

    // Locate the static field holding ContactButtonAction.WHATSAPP_MESSAGE.
    val waMsgStringIdx = enumInsns.indexOfFirst { insn ->
        insn is ReferenceInstruction &&
            (insn.reference as? StringReference)?.string == "WHATSAPP_MESSAGE"
    }
    if (waMsgStringIdx == -1) {
        throw PatchException("Could not find WHATSAPP_MESSAGE in $enumType.<clinit>")
    }

    var waMsgField: FieldReference? = null
    for (i in (waMsgStringIdx + 1)..(waMsgStringIdx + 12).coerceAtMost(enumInsns.size - 1)) {
        val insn = enumInsns[i]
        if (insn.opcode == Opcode.SPUT_OBJECT && insn is ReferenceInstruction) {
            val fRef = insn.reference as? FieldReference
            if (fRef != null && fRef.definingClass == enumType && fRef.type == enumType) {
                waMsgField = fRef
                break
            }
        }
    }
    if (waMsgField == null) {
        throw PatchException("Could not find WHATSAPP_MESSAGE static field in $enumType.<clinit>")
    }

    // Hook ContactButtonResolver.resolveForContact(action, contactInfo, phoneNumber, isPrimary):
    // When action == WHATSAPP_MESSAGE and PatchConfig.isAllowUnsyncedContactsEnabled() is true,
    // return action directly instead of falling back to SMS/Call.
    val resolverMethod = ContactButtonResolverFingerprint.method
    val firstInsn = resolverMethod.getInstruction(0)
    resolverMethod.addInstructions(
        0,
        """
            sget-object t0, $enumType->${waMsgField.name}:$enumType
            if-ne p0, t0, :continue_resolve_button
            invoke-static {}, $EXTENSION_CLASS->isAllowUnsyncedContactsEnabled()Z
            move-result t0
            if-eqz t0, :continue_resolve_button
            return-object p0
        """,
        ExternalLabel("continue_resolve_button", firstInsn),
    )
}

private fun patchPerformContactButtonLogging(contactMethodsField: FieldReference) {
    val resolverMethod = ContactButtonResolverFingerprint.method
    val resolverSig = formatMethodSignature(resolverMethod)
    val actionType = resolverMethod.parameterTypes[0].toString()
    val contactInfoType = resolverMethod.parameterTypes[1].toString()

    if (contactMethodsField.definingClass != contactInfoType || contactMethodsField.type != "Ljava/util/List;") {
        throw PatchException(
            "Unexpected contactMethods field reference: " +
                "${contactMethodsField.definingClass}->${contactMethodsField.name}:${contactMethodsField.type}",
        )
    }

    val handlerClass = mutableClassDefBy(ContactActionHandleMethodFingerprint.classDef.type)
    val performContactButton = handlerClass.methods.firstOrNull { method ->
        method.returnType == "V" &&
            method.parameterTypes.size == 4 &&
            method.parameterTypes.count { it == "Z" } == 2 &&
            method.parameterTypes.contains(contactInfoType) &&
            method.parameterTypes.contains(actionType) &&
            method.implementation?.instructions?.any { insn ->
                insn.opcode == Opcode.INVOKE_STATIC &&
                    insn is ReferenceInstruction &&
                    (insn.reference as? MethodReference)?.let { formatMethodSignature(it) == resolverSig } == true
            } == true
    } ?: throw PatchException(
        "Could not locate ContactActionHandler.performContactButton in ${handlerClass.type}",
    )

    val insns = performContactButton.implementation?.instructions?.toList()
        ?: throw PatchException("performContactButton has no implementation")
    val invokeIdx = insns.indexOfFirst { insn ->
        insn.opcode == Opcode.INVOKE_STATIC &&
            insn is ReferenceInstruction &&
            (insn.reference as? MethodReference)?.let { formatMethodSignature(it) == resolverSig } == true
    }
    val invokeInsn = insns.getOrNull(invokeIdx) as? FiveRegisterInstruction
        ?: throw PatchException("Expected FiveRegisterInstruction for resolveForContact call in performContactButton")
    val moveResultInsn = insns.getOrNull(invokeIdx + 1)
    if (moveResultInsn == null || moveResultInsn.opcode != Opcode.MOVE_RESULT_OBJECT ||
        moveResultInsn !is OneRegisterInstruction
    ) {
        throw PatchException("Expected move-result-object after resolveForContact call in performContactButton")
    }

    val actionReg = formatRegister(performContactButton, invokeInsn.registerC)
    val contactInfoReg = formatRegister(performContactButton, invokeInsn.registerD)
    val phoneReg = formatRegister(performContactButton, invokeInsn.registerE)
    val isPrimaryReg = formatRegister(performContactButton, invokeInsn.registerF)
    val destReg = formatRegister(performContactButton, moveResultInsn.registerA)

    performContactButton.addInstructionsAtControlFlowLabel(
        invokeIdx,
        """
            invoke-static {$actionReg, $contactInfoReg, $phoneReg, $isPrimaryReg}, $resolverSig
            move-result-object t0
            iget-object t1, $contactInfoReg, $contactInfoType->${contactMethodsField.name}:Ljava/util/List;
            invoke-static {$actionReg, t0, $isPrimaryReg, t1}, $EXTENSION_CLASS->logContactButtonResolution(Ljava/lang/Object;Ljava/lang/Object;ZLjava/util/List;)V
            move-object/from16 $destReg, t0
        """,
    )
    performContactButton.removeInstruction(invokeIdx + 6)
    performContactButton.removeInstruction(invokeIdx + 5)
}

private fun patchWidgetWhatsAppChat(openChatSig: String) {
    val widgetMethod = WidgetActionWhatsAppChatFingerprint.method
    val insns = widgetMethod.implementation?.instructions?.toList()
        ?: throw PatchException("WidgetActionActivity WhatsApp method has no implementation")

    val noDataIdIdx = insns.indexOfFirst { insn ->
        insn is ReferenceInstruction &&
            (insn.reference as? StringReference)?.string == "No dataId provided for WhatsApp chat"
    }
    if (noDataIdIdx == -1) {
        throw PatchException("Could not find WhatsApp chat branch in WidgetActionActivity")
    }

    var checkCastIdx = -1
    var methodReg = -1
    var whatsAppMessageType = ""
    var appReg = -1

    for (i in noDataIdIdx downTo (noDataIdIdx - 15).coerceAtLeast(0)) {
        val insn = insns[i]
        if (checkCastIdx == -1 && insn.opcode == Opcode.CHECK_CAST &&
            insn is ReferenceInstruction && insn is OneRegisterInstruction
        ) {
            val typeRef = insn.reference as? TypeReference ?: continue
            checkCastIdx = i
            methodReg = insn.registerA
            whatsAppMessageType = typeRef.type
        }
        if (appReg == -1 && insn.opcode == Opcode.INVOKE_VIRTUAL && insn is ReferenceInstruction) {
            val mRef = insn.reference as? MethodReference ?: continue
            if (mRef.name == "getApplication" && mRef.returnType == "Landroid/app/Application;") {
                val moveInsn = insns.getOrNull(i + 1)
                if (moveInsn != null && moveInsn.opcode == Opcode.MOVE_RESULT_OBJECT &&
                    moveInsn is OneRegisterInstruction
                ) {
                    appReg = moveInsn.registerA
                }
            }
        }
    }

    if (checkCastIdx == -1 || appReg == -1 || whatsAppMessageType.isEmpty()) {
        throw PatchException("Could not resolve WhatsAppMessage check-cast / Application in WidgetActionActivity")
    }

    val whatsAppMsgClass = classDefBy(whatsAppMessageType)
    val ctor = whatsAppMsgClass.methods.firstOrNull { it.name == "<init>" }
        ?: throw PatchException("Could not find constructor on $whatsAppMessageType")
    val stringFields = ctor.implementation?.instructions
        ?.filter { it.opcode == Opcode.IPUT_OBJECT && it is ReferenceInstruction }
        ?.mapNotNull { (it as ReferenceInstruction).reference as? FieldReference }
        ?.filter { it.definingClass == whatsAppMessageType && it.type == "Ljava/lang/String;" }
        ?.toList()
        ?: emptyList()

    if (stringFields.size < 2) {
        throw PatchException("Expected >= 2 String fields on $whatsAppMessageType, found ${stringFields.size}")
    }
    val dataField = stringFields[1]

    widgetMethod.addInstructions(
        checkCastIdx + 1,
        """
            const/4 t0, 0x0
            iget-object t1, v$methodReg, $whatsAppMessageType->${dataField.name}:Ljava/lang/String;
            invoke-static {v$appReg}, $EXTENSION_CLASS->getTargetPackageName(Landroid/content/Context;)Ljava/lang/String;
            move-result-object t2
            invoke-static {t0, v$appReg, t1, t2}, $openChatSig
            return-void
        """,
    )
}

private fun replaceExactConstStringWithDynamicPackage(
    method: MutableMethod,
    target: String,
) {
    val insns = method.implementation?.instructions?.toList()
        ?: throw PatchException("Method ${method.definingClass}->${method.name} has no implementation")
    val matchingIndices = mutableListOf<Pair<Int, Int>>()
    for (i in insns.indices) {
        val insn = insns[i]
        if ((insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
            insn is ReferenceInstruction && insn is OneRegisterInstruction
        ) {
            val str = (insn.reference as? StringReference)?.string
            if (str == target) {
                matchingIndices.add(i to insn.registerA)
            }
        }
    }
    if (matchingIndices.isEmpty()) {
        throw PatchException("Could not find string '$target' in ${method.definingClass}->${method.name}")
    }
    for ((idx, reg) in matchingIndices.asReversed()) {
        replaceConstStringAtIndexWithDynamicPackage(method, idx, reg)
    }
}

private fun replaceConstStringAtIndexWithDynamicPackage(
    method: MutableMethod,
    index: Int,
    destReg: Int,
) {
    method.addInstructionsAtControlFlowLabel(
        index,
        """
            invoke-static {}, $CONFIG_CLASS->getWhatsAppPackageName()Ljava/lang/String;
            move-result-object v$destReg
        """,
    )
    method.removeInstruction(index + 2)
}

private fun formatRegister(method: MutableMethod, reg: Int): String {
    val impl = method.implementation
        ?: throw PatchException("Method ${method.definingClass}->${method.name} has no implementation")
    val paramRegCount = (if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1) +
        method.parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 }
    val firstParamReg = impl.registerCount - paramRegCount
    return if (reg >= firstParamReg) "p${reg - firstParamReg}" else "v$reg"
}

private fun formatMethodSignature(ref: MethodReference): String =
    "${ref.definingClass}->${ref.name}(${ref.parameterTypes.joinToString("")})${ref.returnType}"
