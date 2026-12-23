package org.telegram.tghub

import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * TGHub: "In-app vibration" (Settings > TGHub > Behavior). Telegram has no single place for haptics: about 300 calls
 * of `View.performHapticFeedback` and `Vibrator.vibrate`. While the TMessagesProj module is built, those calls are
 * pointed at `org.telegram.tghub.TGHubHaptics`, which asks the setting and then does the same; the sources stay as
 * they are. Views' long clicks go there too: Android vibrates after them by itself.
 *
 * Ringing (`messenger/voip`) keeps its Vibrator; notifications vibrate through the system, not through these calls.
 * Applied in tghub.gradle.
 */
abstract class TGHubHapticsInstrumentation : AsmClassVisitorFactory<InstrumentationParameters.None> {

    override fun isInstrumentable(classData: ClassData): Boolean =
        classData.className.startsWith("org.telegram.") &&
            !classData.className.startsWith("org.telegram.tghub.TGHubHaptics") &&
            !classData.className.startsWith("org.telegram.messenger.voip.")

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor {
        val api = instrumentationContext.apiVersion.get()
        val views = HashMap<String, Boolean>()
        fun isView(owner: String) = views.getOrPut(owner) {
            val name = owner.replace('/', '.')
            name == VIEW || classContext.loadClassData(name)?.superClasses?.contains(VIEW) == true
        }
        return object : ClassVisitor(api, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): MethodVisitor? {
                val next = super.visitMethod(access, name, descriptor, signature, exceptions) ?: return null
                return object : MethodVisitor(api, next) {
                    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                        if (opcode == Opcodes.INVOKEVIRTUAL) {
                            val receiver = when {
                                name + descriptor in VIEW_CALLS && isView(owner) -> "android/view/View"
                                name + descriptor in VIBRATOR_CALLS && owner == "android/os/Vibrator" -> owner
                                else -> null
                            }
                            if (receiver != null) {
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HAPTICS, name, "(L$receiver;" + descriptor.substring(1), false)
                                return
                            }
                        }
                        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                    }
                }
            }
        }
    }

    private companion object {
        const val VIEW = "android.view.View"
        const val HAPTICS = "org/telegram/tghub/TGHubHaptics"
        val VIEW_CALLS = setOf(
            "performHapticFeedback(I)Z",
            "performHapticFeedback(II)Z",
            "setOnLongClickListener(Landroid/view/View\$OnLongClickListener;)V",
        )
        val VIBRATOR_CALLS = setOf(
            "vibrate(J)V",
            "vibrate([JI)V",
            "vibrate(Landroid/os/VibrationEffect;)V",
        )
    }
}
