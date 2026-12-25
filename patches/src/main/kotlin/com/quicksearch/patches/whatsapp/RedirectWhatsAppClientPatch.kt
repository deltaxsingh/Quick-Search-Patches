package com.quicksearch.patches.whatsapp

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.quicksearch.patches.shared.Constants.COMPATIBILITY_QUICK_SEARCH

private const val EXTENSION_CLASS =
    "Lcom/quicksearch/extension/whatsapp/WhatsAppClientExtension;"
private const val OFFICIAL_WHATSAPP_PACKAGE = "com.whatsapp"

@Suppress("unused")
val redirectWhatsAppClientPatch = patch(
    name = "Redirect WhatsApp to third-party client",
    description = "Redirects Quick Search's WhatsApp contact shortcuts and typed phone-number pill " +
        "to a third-party WhatsApp client (default: Wupp) with automatic E.164 country-code " +
        "normalization for local numbers. Leaves WhatsApp voice/video calls and WhatsApp Business unchanged.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_QUICK_SEARCH)

    extendWith("extensions/extension.mpe")

    val whatsappPackageName by stringOption(
        key = "whatsappPackageName",
        default = "com.wupp.app",
        values = mapOf(
            "Wupp" to "com.wupp.app",
        ),
        title = "WhatsApp client package name",
        description = "Package name of the third-party WhatsApp client to open for WhatsApp chats (default: com.wupp.app).",
        required = true,
    )

    val allowUnsyncedContacts by booleanOption(
        key = "allowUnsyncedContacts",
        default = false,
        title = "Allow unsynced contacts",
        description = "Enable the WhatsApp contact shortcut on all contacts with a phone number, " +
            "even without synced official WhatsApp rows in Android Contacts.",
        required = true,
    )

    execute {
        val targetPackage = whatsappPackageName!!.trim()
        if (targetPackage.isEmpty() || !targetPackage.contains('.')) {
            throw PatchException("Invalid WhatsApp client package name: '$targetPackage'")
        }

        // 1. Bake the configured target package into WhatsAppClientExtension.getTargetPackageName().
        ExtensionGetTargetPackageFingerprint.method.returnEarly(targetPackage)

        // 2. Replace "com.whatsapp" in ContactActionProvider.WHATSAPP so Quick Search detects the
        //    third-party client as installed in settings, onboarding, and contact button availability.
        replaceExactConstString(
            method = ContactActionProviderClinitFingerprint.method,
            target = OFFICIAL_WHATSAPP_PACKAGE,
            replacement = targetPackage,
        )

        // 3. Replace "com.whatsapp" in WhatsAppActions.openWhatsAppChat$default wrapper.
        replaceExactConstString(
            method = OpenWhatsAppChatDefaultFingerprint.method,
            target = OFFICIAL_WHATSAPP_PACKAGE,
            replacement = targetPackage,
        )

        // 4. Replace "com.whatsapp" in ContactActionsPopup installed check (leaving com.whatsapp.w4b intact).
        val popupCheckIndex = ContactActionsPopupWhatsAppCheckFingerprint.instructionMatches.first().index
        val popupCheckInsn = ContactActionsPopupWhatsAppCheckFingerprint.method.getInstruction(popupCheckIndex)
        if (popupCheckInsn !is OneRegisterInstruction) {
            throw PatchException("Unexpected instruction at ContactActionsPopup WhatsApp check")
        }
        ContactActionsPopupWhatsAppCheckFingerprint.method.replaceInstruction(
            popupCheckIndex,
            """const-string v${popupCheckInsn.registerA}, "$targetPackage" """,
        )

        // 5. Patch SearchQuickActionPills.findWhatsAppNumber (typed phone-number pill):
        //    - Replace "com.whatsapp" with targetPackage so the pill appears when Wupp is installed.
        //    - Extract Quick Search's bundled libphonenumber references (PhoneNumberUtil field,
        //      resolveRegion, parse, isValidNumber, format) and wire them into
        //      WhatsAppClientExtension.tryFormatE164Bridge for local-number E.164 normalization.
        val pillMatches = FindWhatsAppNumberPillFingerprint.instructionMatches
        val pillMethod = FindWhatsAppNumberPillFingerprint.method

        val pillConstStringInsn = pillMethod.getInstruction(pillMatches[0].index) as OneRegisterInstruction
        pillMethod.replaceInstruction(
            pillMatches[0].index,
            """const-string v${pillConstStringInsn.registerA}, "$targetPackage" """,
        )

        val phoneUtilField = pillMatches[2].fieldReference
        val resolveRegionMethod = pillMatches[3].methodReference
        val parseMethod = pillMatches[4].methodReference
        val isValidMethod = pillMatches[5].methodReference
        val formatMethod = pillMatches[7].methodReference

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
        //    - Normalize local numbers / JIDs to E.164 so Wupp receives the country code in wa.me/<digits>.
        //    - Ensure any direct "com.whatsapp" caller is also redirected to targetPackage while
        //      preserving WhatsApp Business ("com.whatsapp.w4b").
        val openChatMethod = OpenWhatsAppChatByNumberFingerprint.method
        val openChatSig = formatMethodSignature(openChatMethod)
        openChatMethod.addInstructions(
            0,
            """
                invoke-static {p1, p2}, $EXTENSION_CLASS->normalizePhoneNumber(Landroid/app/Application;Ljava/lang/String;)Ljava/lang/String;
                move-result-object p2
                invoke-static {p3}, $EXTENSION_CLASS->redirectPackageIfOfficialWhatsApp(Ljava/lang/String;)Ljava/lang/String;
                move-result-object p3
            """,
        )

        // 7. Redirect Home Screen custom widget WhatsAppMessage shortcut (WidgetActionActivity)
        //    away from official WhatsApp's ContactsProvider dataId intent (unsupported by Wupp)
        //    to openWhatsAppChat(null, application, method.data, targetPackage).
        patchWidgetWhatsAppChat(openChatSig, targetPackage)

        // 8. Optional: enable ContactButtonAction.WHATSAPP_MESSAGE on unsynced contacts when requested.
        if (allowUnsyncedContacts == true) {
            enableWhatsAppButtonWithoutSyncedMethod()
        }
    }
}

private fun patchWidgetWhatsAppChat(openChatSig: String, targetPackage: String) {
    val widgetMethod = WidgetActionWhatsAppChatFingerprint.method
    val insns = widgetMethod.implementation?.instructions?.toList()
        ?: throw PatchException("WidgetActionActivity WhatsApp method has no implementation")

    // Locate "No dataId provided for WhatsApp chat" and walk backwards to find:
    //   invoke-virtual {activity} Activity->getApplication()Application
    //   move-result-object appReg
    //   ...
    //   check-cast methodReg, L<WhatsAppMessage>;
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

    // Resolve ContactMethod.WhatsAppMessage.data (2nd String field initialized in its constructor).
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
            const-string t2, "$targetPackage"
            invoke-static {t0, v$appReg, t1, t2}, $openChatSig
            return-void
        """,
    )
}

private fun enableWhatsAppButtonWithoutSyncedMethod() {
    val clinit = ContactButtonActionClinitFingerprint.method
    val enumClass = ContactButtonActionClinitFingerprint.classDef
    val insns = clinit.implementation?.instructions?.toList()
        ?: throw PatchException("ContactButtonAction.<clinit> has no implementation")

    // Dynamically locate the bitmask bit for `availableWithoutMethod` by comparing CALL
    // (availableWithoutMethod = true -> bit clear) vs WHATSAPP_MESSAGE (false -> bit set)
    // and cross-checking the constructor's `and-int/lit16` bit checks.
    val ctor = enumClass.methods.firstOrNull {
        it.name == "<init>" && it.parameterTypes.lastOrNull() == "I"
    } ?: throw PatchException("Could not find ContactButtonAction default-mask constructor")

    val ctorInsns = ctor.implementation?.instructions?.toList()
        ?: throw PatchException("ContactButtonAction constructor has no implementation")

    // In ContactButtonAction(labelRes, provider, drawableRes, iconStyle, messagingApp,
    //   requiresCallPermission, methodMatches, cardAction, usesNumberMatch, requiresDataId,
    //   availableWithoutMethod, allowsAnyProviderMethod, launch):
    // Find the bitmask literals checked via AND_INT_LIT16 / AND_INT_LIT8 before assigning boolean fields.
    // Specifically, `availableWithoutMethod` is the second-to-last boolean parameter (bit 1024 / 0x400).
    val bitMasks = ctorInsns
        .filter { it.opcode == Opcode.AND_INT_LIT8 || it.opcode == Opcode.AND_INT_LIT16 }
        .mapNotNull { (it as? NarrowLiteralInstruction)?.narrowLiteral }

    // Default mask bit for availableWithoutMethod is 0x400 (1024). Verify it exists in constructor.
    val availableWithoutMethodBit = 1024
    if (availableWithoutMethodBit !in bitMasks) {
        throw PatchException(
            "Expected availableWithoutMethod bit $availableWithoutMethodBit in ContactButtonAction ctor masks $bitMasks",
        )
    }

    // Find `const-string "WHATSAPP_MESSAGE"` in <clinit>, and update the `const/16` mask right before it.
    val waMsgStringIdx = insns.indexOfFirst { insn ->
        insn is ReferenceInstruction &&
            (insn.reference as? StringReference)?.string == "WHATSAPP_MESSAGE"
    }
    if (waMsgStringIdx == -1) {
        throw PatchException("Could not find WHATSAPP_MESSAGE in ContactButtonAction.<clinit>")
    }

    var maskIdx = -1
    var maskReg = -1
    var maskVal = -1
    for (i in (waMsgStringIdx - 1) downTo (waMsgStringIdx - 10).coerceAtLeast(0)) {
        val insn = insns[i]
        if ((insn.opcode == Opcode.CONST_16 || insn.opcode == Opcode.CONST) &&
            insn is OneRegisterInstruction && insn is NarrowLiteralInstruction
        ) {
            val value = insn.narrowLiteral
            if ((value and availableWithoutMethodBit) != 0 && value > 256) {
                maskIdx = i
                maskReg = insn.registerA
                maskVal = value
                break
            }
        }
    }

    if (maskIdx == -1) {
        throw PatchException("Could not find default bitmask for WHATSAPP_MESSAGE in ContactButtonAction.<clinit>")
    }

    val updatedMask = maskVal and availableWithoutMethodBit.inv()
    clinit.replaceInstruction(
        maskIdx,
        "const/16 v$maskReg, 0x${updatedMask.toString(16)}",
    )
}

private fun replaceExactConstString(
    method: app.morphe.patcher.util.proxy.mutableTypes.MutableMethod,
    target: String,
    replacement: String,
) {
    val insns = method.implementation?.instructions?.toList()
        ?: throw PatchException("Method ${method.definingClass}->${method.name} has no implementation")
    var replaced = 0
    for (i in insns.indices) {
        val insn = insns[i]
        if ((insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
            insn is ReferenceInstruction && insn is OneRegisterInstruction
        ) {
            val str = (insn.reference as? StringReference)?.string
            if (str == target) {
                method.replaceInstruction(i, """const-string v${insn.registerA}, "$replacement" """)
                replaced++
            }
        }
    }
    if (replaced == 0) {
        throw PatchException("Could not find string '$target' in ${method.definingClass}->${method.name}")
    }
}

private fun formatMethodSignature(ref: MethodReference): String =
    "${ref.definingClass}->${ref.name}(${ref.parameterTypes.joinToString("")})${ref.returnType}"
