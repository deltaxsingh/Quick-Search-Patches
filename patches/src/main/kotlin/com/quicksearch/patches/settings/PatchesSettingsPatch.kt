package com.quicksearch.patches.settings

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val CONFIG_CLASS = "Lcom/quicksearch/extension/config/PatchConfig;"
private const val SETTINGS_DIALOG_CLASS = "Lcom/quicksearch/extension/settings/PatchesSettingsDialog;"

/**
 * Shared internal patch that initializes runtime PatchConfig on activity startup and injects a
 * native "Patches" category row into Quick Search's stock Settings screen.
 */
internal val patchesSettingsBasePatch = patch {
    extendWith("extensions/extension.mpe")

    execute {
        // 1. Eagerly initialize PatchConfig from SharedPreferences when Quick Search starts.
        MainActivityOnCreateFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, $CONFIG_CLASS->init(Landroid/content/Context;)V
            """,
        )
        OverlayActivityOnCreateFingerprint.method.addInstructions(
            0,
            """
                invoke-static {p0}, $CONFIG_CLASS->init(Landroid/content/Context;)V
            """,
        )

        // 2. Inject a native "Patches" SettingsCardItem into SettingsScreen's navigationItems list
        //    right after "More options" (settings_more_options_title).
        val settingsMethod = SettingsScreenNavigationListFingerprint.method
        val settingsClass = SettingsScreenNavigationListFingerprint.classDef
        val contextField = settingsClass.fields.firstOrNull { it.type == "Landroid/content/Context;" }
            ?: throw PatchException("Could not locate Context field on ${settingsClass.type}")

        val moreOptionsResIdx = SettingsScreenNavigationListFingerprint.instructionMatches[1].index
        val insns = settingsMethod.implementation?.instructions?.toList()
            ?: throw PatchException("SettingsScreen method has no implementation")

        // Walk forward from `const vX, R.string.settings_more_options_title` to locate:
        //   new-instance vItem, LSettingsCardItem;
        //   ...
        //   const/16 vMask, <defaultMask>
        //   invoke-direct/range {vStart..vEnd}, LSettingsCardItem;-><init>(..., LFunction0;, I)V
        //   invoke-virtual {vList, vItem}, LListBuilder;->add(Ljava/lang/Object;)Z
        var cardInitIdx = -1
        var cardType = ""
        var function0Type = ""
        var iconReg = -1
        var defaultMask = -1
        var listAddIdx = -1
        var listReg = -1

        val searchEnd = (moreOptionsResIdx + 45).coerceAtMost(insns.size - 1)
        for (i in moreOptionsResIdx..searchEnd) {
            val insn = insns[i]
            if (insn.opcode == Opcode.INVOKE_DIRECT_RANGE &&
                insn is ReferenceInstruction &&
                insn is RegisterRangeInstruction
            ) {
                val mRef = insn.reference as? MethodReference ?: continue
                if (mRef.name == "<init>" &&
                    mRef.parameterTypes.size >= 4 &&
                    mRef.parameterTypes[0] == "Ljava/lang/String;" &&
                    mRef.parameterTypes[1] == "Ljava/lang/String;" &&
                    mRef.parameterTypes.last() == "I"
                ) {
                    val next = insns.getOrNull(i + 1)
                    if (next != null &&
                        next.opcode == Opcode.INVOKE_VIRTUAL &&
                        next is ReferenceInstruction &&
                        next is FiveRegisterInstruction
                    ) {
                        val addRef = next.reference as? MethodReference
                        if (addRef != null && addRef.name == "add") {
                            cardInitIdx = i
                            cardType = mRef.definingClass
                            function0Type = mRef.parameterTypes[mRef.parameterTypes.size - 2].toString()
                            // Range regs are [this, title, desc, icon, ... , mask].
                            iconReg = insn.startRegister + 3
                            listAddIdx = i + 1
                            listReg = next.registerC

                            // Find the constant assigned to the mask register (last register in range).
                            val maskReg = insn.startRegister + insn.registerCount - 1
                            for (j in (i - 1) downTo moreOptionsResIdx) {
                                val prev = insns[j]
                                if ((prev.opcode == Opcode.CONST_16 || prev.opcode == Opcode.CONST) &&
                                    prev is OneRegisterInstruction &&
                                    prev is NarrowLiteralInstruction &&
                                    prev.registerA == maskReg
                                ) {
                                    defaultMask = prev.narrowLiteral
                                    break
                                }
                            }
                            break
                        }
                    }
                }
            }
        }

        if (cardInitIdx == -1 || listAddIdx == -1 || defaultMask == -1) {
            throw PatchException(
                "Could not locate More Options SettingsCardItem construction in ${settingsClass.type} " +
                    "(cardInitIdx=$cardInitIdx, listAddIdx=$listAddIdx, defaultMask=$defaultMask)",
            )
        }

        settingsMethod.addInstructions(
            listAddIdx + 1,
            """
                iget-object t0, p0, ${settingsClass.type}->${contextField.name}:Landroid/content/Context;
                const-class t1, $cardType
                const-class t2, $function0Type
                const/16 t3, 0x${defaultMask.toString(16)}
                invoke-static {t1, t2, t3}, $SETTINGS_DIALOG_CLASS->configureCardMetadata(Ljava/lang/Class;Ljava/lang/Class;I)V
                invoke-static {v$listReg, t0, v$iconReg}, $SETTINGS_DIALOG_CLASS->appendPatchesSettingsItem(Ljava/util/List;Landroid/content/Context;Ljava/lang/Object;)V
            """,
        )
    }
}
