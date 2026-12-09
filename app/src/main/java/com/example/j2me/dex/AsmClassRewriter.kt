package com.example.j2me.dex

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.JSRInlinerAdapter

/**
 * Rewrites J2ME Java .class bytecode prior to dx conversion:
 * - Inlines JSR/RET subroutines (forbidden in Dalvik DEX)
 * - Redirects Class.getResourceAsStream, Class.forName, System.getProperty/exit/gc,
 *   and Runtime.exit/gc/freeMemory/totalMemory to com.example.j2me.cldc.CldcBridge
 * - Ensures valid class version >= V1_5 cleanly accepted by Dalvik dx
 */
object AsmClassRewriter {

    private const val BRIDGE_OWNER = "com/example/j2me/cldc/CldcBridge"

    fun rewrite(
        classBytes: ByteArray,
        skipDebug: Boolean = false
    ): ByteArray {
        val reader = ClassReader(classBytes)
        val writer = ClassWriter(if (skipDebug) ClassWriter.COMPUTE_MAXS else 0)
        val flags = ClassReader.EXPAND_FRAMES or (if (skipDebug) ClassReader.SKIP_DEBUG else 0)

        val visitor = object : ClassVisitor(Opcodes.ASM9, writer) {
            override fun visit(
                version: Int,
                access: Int,
                name: String?,
                signature: String?,
                superName: String?,
                interfaces: Array<out String>?
            ) {
                val safeVersion = if ((version and 0xFFFF) < Opcodes.V1_5) Opcodes.V1_5 else version
                // Strip deprecated/problematic ACC_SUPER conflicts or keep standard flags
                super.visit(safeVersion, access, name, signature, superName, interfaces)
            }

            override fun visitMethod(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                exceptions: Array<out String>?
            ): MethodVisitor? {
                val mv = super.visitMethod(access, name, descriptor, signature, exceptions) ?: return null
                val j2meMethodVisitor = object : MethodVisitor(Opcodes.ASM9, mv) {
                    override fun visitMethodInsn(
                        opcode: Int,
                        owner: String?,
                        mName: String?,
                        mDesc: String?,
                        isInterface: Boolean
                    ) {
                        if (owner == "java/lang/Class" &&
                            mName == "getResourceAsStream" &&
                            mDesc == "(Ljava/lang/String;)Ljava/io/InputStream;"
                        ) {
                            super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                BRIDGE_OWNER,
                                "getResourceAsStream",
                                "(Ljava/lang/Class;Ljava/lang/String;)Ljava/io/InputStream;",
                                false
                            )
                            return
                        }
                        if (owner == "java/lang/Class" &&
                            mName == "forName" &&
                            mDesc == "(Ljava/lang/String;)Ljava/lang/Class;"
                        ) {
                            super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                BRIDGE_OWNER,
                                "forName",
                                "(Ljava/lang/String;)Ljava/lang/Class;",
                                false
                            )
                            return
                        }
                        if (owner == "java/lang/System" &&
                            mName == "getProperty" &&
                            mDesc == "(Ljava/lang/String;)Ljava/lang/String;"
                        ) {
                            super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                BRIDGE_OWNER,
                                "getProperty",
                                "(Ljava/lang/String;)Ljava/lang/String;",
                                false
                            )
                            return
                        }
                        if (owner == "java/lang/System" && mName == "exit" && mDesc == "(I)V") {
                            super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                BRIDGE_OWNER,
                                "exit",
                                "(I)V",
                                false
                            )
                            return
                        }
                        if (owner == "java/lang/System" && mName == "gc" && mDesc == "()V") {
                            super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                BRIDGE_OWNER,
                                "gc",
                                "()V",
                                false
                            )
                            return
                        }
                        if (owner == "java/lang/Runtime") {
                            when {
                                mName == "exit" && mDesc == "(I)V" -> {
                                    super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        "runtimeExit",
                                        "(Ljava/lang/Runtime;I)V",
                                        false
                                    )
                                    return
                                }
                                mName == "gc" && mDesc == "()V" -> {
                                    super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        "runtimeGc",
                                        "(Ljava/lang/Runtime;)V",
                                        false
                                    )
                                    return
                                }
                                mName == "freeMemory" && mDesc == "()J" -> {
                                    super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        "freeMemory",
                                        "(Ljava/lang/Runtime;)J",
                                        false
                                    )
                                    return
                                }
                                mName == "totalMemory" && mDesc == "()J" -> {
                                    super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        "totalMemory",
                                        "(Ljava/lang/Runtime;)J",
                                        false
                                    )
                                    return
                                }
                            }
                        }
                        super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface)
                    }
                }
                return JSRInlinerAdapter(j2meMethodVisitor, access, name, descriptor, signature, exceptions)
            }
        }

        reader.accept(visitor, flags)
        return writer.toByteArray()
    }

    /**
     * Generates a minimal empty stub class so obfuscated/broken auxiliary classes
     * inside malformed JARs never crash DEX compilation of the game's real classes.
     */
    fun generateFallbackStubClass(internalName: String, superName: String = "java/lang/Object"): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V1_6, Opcodes.ACC_PUBLIC, internalName, null, superName, null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null)
        mv.visitCode()
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(1, 1)
        mv.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }
}
