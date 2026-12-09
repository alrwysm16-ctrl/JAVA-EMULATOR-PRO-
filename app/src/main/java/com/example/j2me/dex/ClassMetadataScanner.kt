package com.example.j2me.dex

import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type

data class ScannedClassMetadata(
    val thisClass: String,
    val superClass: String?,
    val interfaces: List<String>,
    val hasStartApp: Boolean,
    val methodCount: Int,
    val referencedClasses: Set<String>
)

/**
 * Fast ASM-based Java .class scanner used for MIDlet discovery, J2ME API profiling,
 * and compatibility reporting without loading classes or running an interpreter parser.
 */
object ClassMetadataScanner {

    fun scan(classBytes: ByteArray): ScannedClassMetadata? {
        if (classBytes.size < 10) return null
        if (classBytes[0] != 0xCA.toByte() ||
            classBytes[1] != 0xFE.toByte() ||
            classBytes[2] != 0xBA.toByte() ||
            classBytes[3] != 0xBE.toByte()
        ) {
            return null
        }
        return runCatching {
            val refs = linkedSetOf<String>()
            var thisName = ""
            var superName: String? = null
            var ifaces: List<String> = emptyList()
            var hasStartApp = false
            var methodCount = 0

            val cr = ClassReader(classBytes)
            cr.accept(object : ClassVisitor(Opcodes.ASM9) {
                override fun visit(
                    version: Int,
                    access: Int,
                    name: String?,
                    signature: String?,
                    sup: String?,
                    interfaces: Array<out String>?
                ) {
                    thisName = name ?: ""
                    superName = sup
                    if (sup != null) refs.add(sup)
                    if (interfaces != null) {
                        ifaces = interfaces.toList()
                        refs.addAll(interfaces)
                    }
                }

                override fun visitField(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    value: Any?
                ): FieldVisitor? {
                    addDescriptorRefs(descriptor, refs)
                    return null
                }

                override fun visitMethod(
                    access: Int,
                    name: String?,
                    descriptor: String?,
                    signature: String?,
                    exceptions: Array<out String>?
                ): MethodVisitor {
                    methodCount++
                    if (name == "startApp" && descriptor == "()V") {
                        hasStartApp = true
                    }
                    addDescriptorRefs(descriptor, refs)
                    exceptions?.forEach { refs.add(it) }
                    return object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitTypeInsn(opcode: Int, type: String?) {
                            addInternalOrArrayRef(type, refs)
                        }

                        override fun visitFieldInsn(opcode: Int, owner: String?, name: String?, descriptor: String?) {
                            addInternalOrArrayRef(owner, refs)
                            addDescriptorRefs(descriptor, refs)
                        }

                        override fun visitMethodInsn(
                            opcode: Int,
                            owner: String?,
                            name: String?,
                            descriptor: String?,
                            isInterface: Boolean
                        ) {
                            addInternalOrArrayRef(owner, refs)
                            addDescriptorRefs(descriptor, refs)
                        }

                        override fun visitTryCatchBlock(
                            start: org.objectweb.asm.Label?,
                            end: org.objectweb.asm.Label?,
                            handler: org.objectweb.asm.Label?,
                            type: String?
                        ) {
                            if (type != null) refs.add(type)
                        }

                        override fun visitLocalVariable(
                            name: String?,
                            descriptor: String?,
                            signature: String?,
                            start: org.objectweb.asm.Label?,
                            end: org.objectweb.asm.Label?,
                            index: Int
                        ) {
                            addDescriptorRefs(descriptor, refs)
                        }

                        override fun visitLdcInsn(value: Any?) {
                            if (value is Type) {
                                addTypeRef(value, refs)
                            }
                        }

                        override fun visitMultiANewArrayInsn(descriptor: String?, numDimensions: Int) {
                            addDescriptorRefs(descriptor, refs)
                        }
                    }
                }

                override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? {
                    addDescriptorRefs(descriptor, refs)
                    return null
                }
            }, ClassReader.SKIP_FRAMES)

            ScannedClassMetadata(
                thisClass = thisName,
                superClass = superName,
                interfaces = ifaces,
                hasStartApp = hasStartApp,
                methodCount = methodCount,
                referencedClasses = refs
            )
        }.getOrNull()
    }

    private fun addInternalOrArrayRef(raw: String?, out: MutableSet<String>) {
        if (raw.isNullOrBlank()) return
        if (raw.startsWith("[")) {
            runCatching { addTypeRef(Type.getType(raw), out) }
        } else {
            out.add(raw)
        }
    }

    private fun addDescriptorRefs(desc: String?, out: MutableSet<String>) {
        if (desc.isNullOrBlank()) return
        runCatching {
            if (desc.startsWith("(")) {
                val mt = Type.getMethodType(desc)
                mt.argumentTypes.forEach { addTypeRef(it, out) }
                addTypeRef(mt.returnType, out)
            } else {
                addTypeRef(Type.getType(desc), out)
            }
        }
    }

    private fun addTypeRef(t: Type, out: MutableSet<String>) {
        when (t.sort) {
            Type.OBJECT -> out.add(t.internalName)
            Type.ARRAY -> addTypeRef(t.elementType, out)
        }
    }
}
