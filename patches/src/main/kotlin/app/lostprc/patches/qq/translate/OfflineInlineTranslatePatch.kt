package app.lostprc.patches.qq.translate

import app.lostprc.patches.shared.Constants.COMPATIBILITY_QQ_ENGLISH
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableField
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableField

private const val ROW = "Lapp/lostprc/extension/InlineTranslation;"
private const val SLOT = "lostprcTranslationRow"
private const val OWNER = "$COMPONENT->$SLOT:$ROW"
private const val ACTION = "$ITEM->$SLOT:$ROW"
private const val BASE = "Lcom/tencent/mobileqq/aio/msglist/holder/component/BaseContentComponent;"
private const val SELECT = "$CONTENT->h()Lcom/tencent/qqnt/aio/widget/SelectableLinearLayout;"
private const val BIND = "$ITEM->l(Lmt3/c;)V"
private const val CTOR = "$ITEM-><init>(Landroid/content/Context;$MESSAGE)V"
private const val VIEW = "Landroid/view/View;"

@Suppress("unused")
val offlineInlineTranslatePatch = bytecodePatch(
    name = "Offline inline translate",
    description = "Translates selected message text on device and shows a dismissible translation below the original bubble.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_QQ_ENGLISH)
    dependsOn(translateExtension)
    execute {
        val component = mutableClassDefBy(COMPONENT)
        val item = mutableClassDefBy(ITEM)
        fun field(owner: String, name: String, type: String) {
            val cls = if (owner == ITEM) item else component
            val f = MutableField(ImmutableField(owner, name, type, AccessFlags.PUBLIC.value, null, emptySet(), emptySet()))
            check(cls.fields.add(f)); cls.instanceFields.add(f)
        }
        field(COMPONENT, SLOT, ROW)
        field(ITEM, SLOT, ROW)

        // Only menu creation captures views/identity. O1 does not inspect any message.
        // In f2 v1..v4 are dead after addAll; in U1 v4..v7 are dead after adding stock bd.
        fun makeAction(action: String, tmp: String, msg: String, high: String, view: String) = """
            new-instance $action, $ITEM
            invoke-virtual {p0}, Lcom/tencent/mvi/mvvm/framework/FrameworkVB;->getMContext()Landroid/content/Context;
            move-result-object $tmp
            invoke-virtual {p0}, $BASE->e2()$MESSAGE
            move-result-object $msg
            invoke-direct {$action, $tmp, $msg}, $CTOR
            invoke-virtual {p0}, $COMPONENT->C2()$CONTENT
            move-result-object $tmp
            invoke-virtual {$tmp}, $SELECT
            move-result-object $tmp
            invoke-virtual {$action, $tmp}, $BIND
            invoke-virtual {$msg}, $MESSAGE->getMsgId()J
            move-result-wide $msg
            iget-object $tmp, p0, $OWNER
            invoke-virtual {p0}, $COMPONENT->P1()$VIEW
            move-result-object $view
            invoke-static {$tmp, $view, $msg, $high}, $ROW->capture($ROW${VIEW}J)$ROW
            move-result-object $tmp
            iput-object $tmp, p0, $OWNER
            iput-object $tmp, $action, $ACTION
        """
        val menu = component.methods.single { it.name == "f2" && it.returnType == "Ljava/util/List;" }
        val append = menu.anchor("Ljava/util/ArrayList;->addAll(Ljava/util/Collection;)Z")
        check(menu.implementation!!.registerCount == 16 && menu.anchor(CTOR, append) < menu.anchor(BIND, append))
        // v8 is the now-consumed stock array. v5..v7 remain live constants.
        menu.addInstructions(append + 1, makeAction("v1", "v2", "v3", "v4", "v8") + """
            const/16 v2, 0x8
            invoke-virtual {v0, v2, v1}, Ljava/util/ArrayList;->add(ILjava/lang/Object;)V
        """)
        val selection = component.methods.single { it.name == "U1" && it.parameterTypes.isEmpty() }
        val bound = selection.anchor(BIND)
        val add = "Lcom/tencent/qqnt/aio/menu/ui/c;->a(Lcom/tencent/qqnt/aio/menu/ui/e;)V"
        check(selection.implementation!!.registerCount == 10 && selection.anchor(CTOR) < bound &&
            (selection.implementation!!.instructions[bound + 1] as? ReferenceInstruction)?.reference.toString() == add)
        // v8 is dead here; v0..v3 still hold the event, selectable, full menu and selection menu.
        selection.addInstructions(bound + 2, makeAction("v4", "v5", "v6", "v7", "v8") + "invoke-virtual {v3, v4}, $add")

        for ((name, body) in mapOf("c" to "const v0, 0x00f04f54\nreturn v0",
            "g" to "const-string/jumbo v0, \"OfflineInlineTranslateMenuItem\"\nreturn-object v0",
            "h" to "const-string/jumbo v0, \"Offline inline translate\"\nreturn-object v0")) {
            val method = item.methods.single { it.name == name }
            check(method.implementation!!.registerCount == 4)
            method.addInstructionsWithLabels(0, "iget-object v0, p0, $ACTION\nif-eqz v0, :next\n$body",
                ExternalLabel("next", method.implementation!!.instructions.first()))
        }
        val click = item.methods.single { it.name == "k" }
        // The nonblank branch targets const-class. Insert AFTER it so incoming jumps
        // cannot skip us. v1 is the normalized selection; v2 stays live on fall-through.
        val api = "Lcom/tencent/qqnt/aio/translate/api/IAIOTranslateApi;"
        val code = click.implementation!!.instructions
        val launch = code.indices.single { code[it].opcode == Opcode.CONST_CLASS &&
            (code[it] as ReferenceInstruction).reference.toString() == api }
        check(click.implementation!!.registerCount == 12 && click.anchor("Lmt3/c;->f()Ljava/lang/CharSequence;") < launch &&
            click.anchor("$api->openTranslatePage(Landroid/app/Activity;Ljava/lang/String;)V") > launch)
        click.addInstructionsWithLabels(launch + 1, """
            iget-object v3, p0, $ACTION
            if-eqz v3, :next
            invoke-virtual {v1}, Ljava/lang/Object;->toString()Ljava/lang/String;
            move-result-object v1
            invoke-virtual {v3, v1}, $ROW->translate(Ljava/lang/String;)V
            return-void
        """, ExternalLabel("next", code[launch + 1]))
        // Only our item jumps directly into the inspected selection path, rather than
        // delegating to an unknown QQ quick-fix redirector that could launch stock Translate.
        val selectText = click.anchor("$ITEM->c:Landroid/content/Context;")
        click.addInstructionsWithLabels(0, """
            iget-object v0, p0, $ACTION
            if-eqz v0, :next
            invoke-virtual {v0}, $ROW->current()Z
            move-result v1
            if-nez v1, :selectText
            return-void
        """, ExternalLabel("next", click.implementation!!.instructions.first()),
            ExternalLabel("selectText", click.implementation!!.instructions[selectText]))

        // Invalidate *before* stock code (including quick-fix/early returns). O1 p0=v17
        // cannot be used directly by iget/iput (4-bit operands); v0/v1 are dead at entry.
        for ((name, regs) in mapOf("O1" to 21, "W1" to 4, "onDestroy" to 5)) {
            val method = component.methods.single { it.name == name }
            check(method.implementation!!.registerCount == regs)
            method.addInstructionsWithLabels(0, """
                move-object/from16 v0, p0
                iget-object v1, v0, $OWNER
                if-eqz v1, :next
                invoke-virtual {v1}, $ROW->clear()V
                const/4 v1, 0x0
                iput-object v1, v0, $OWNER
            """, ExternalLabel("next", method.implementation!!.instructions.first()))
        }
    }
}
