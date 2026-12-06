package com.example.j2me.vm

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.Collections

sealed interface CpEntry {
    data class Utf8(val value: String) : CpEntry
    data class IntegerVal(val value: Int) : CpEntry
    data class FloatVal(val value: Float) : CpEntry
    data class LongVal(val value: Long) : CpEntry
    data class DoubleVal(val value: Double) : CpEntry
    data class ClassRef(val nameIndex: Int) : CpEntry
    data class StringRef(val stringIndex: Int) : CpEntry
    data class MemberRef(val tag: Int, val classIndex: Int, val nameAndTypeIndex: Int) : CpEntry
    data class NameAndType(val nameIndex: Int, val descriptorIndex: Int) : CpEntry
    data class MethodHandle(val referenceKind: Int, val referenceIndex: Int) : CpEntry
    data class MethodType(val descriptorIndex: Int) : CpEntry
    data class DynamicRef(val bootstrapMethodAttrIndex: Int, val nameAndTypeIndex: Int) : CpEntry
    data object EmptySlot : CpEntry
}

data class ResolvedMemberRef(
    val owner: String,
    val name: String,
    val descriptor: String,
    val paramCount: Int,
    val paramSlotTypes: CharArray,
    val returnType: Char,
    val scopedFieldKey: String
)

data class ExceptionHandler(
    val startPc: Int,
    val endPc: Int,
    val handlerPc: Int,
    val catchType: String? // null means finally / catch-all
)

data class FieldInfo(
    val accessFlags: Int,
    val name: String,
    val descriptor: String,
    val constantValue: Any? = null
) {
    val isStatic: Boolean get() = (accessFlags and 0x0008) != 0
}

data class MethodInfo(
    val accessFlags: Int,
    val name: String,
    val descriptor: String,
    val maxStack: Int,
    val maxLocals: Int,
    val code: ByteArray,
    val exceptionTable: List<ExceptionHandler>
) {
    val isStatic: Boolean get() = (accessFlags and 0x0008) != 0
    val isSynchronized: Boolean get() = (accessFlags and 0x0020) != 0
    val isNative: Boolean get() = (accessFlags and 0x0100) != 0
    val isAbstract: Boolean get() = (accessFlags and 0x0400) != 0
    val paramSlotTypes: CharArray = DescriptorParser.parse(descriptor).slotTypes
}

class ClassFile(
    val minorVersion: Int,
    val majorVersion: Int,
    val constantPool: Array<CpEntry?>,
    val accessFlags: Int,
    val thisClass: String,
    val superClass: String?,
    val interfaces: List<String>,
    val fields: List<FieldInfo>,
    val methods: List<MethodInfo>
) {
    val staticFields: MutableMap<String, Any?> = Collections.synchronizedMap(HashMap())
    val clinitLock = Any()
    @Volatile var clinitExecuted = false
    @Volatile var clinitInProgress = false

    private val methodLookup: Map<String, MethodInfo> = methods.associateBy { "${it.name}:${it.descriptor}" }
    private val fieldLookup: Map<String, FieldInfo> = fields.associateBy { it.name }

    // Hot-path constant pool resolution caches to avoid repeated Triple/String allocations
    private val resolvedClassNames = arrayOfNulls<String>(constantPool.size)
    private val resolvedMembers = arrayOfNulls<ResolvedMemberRef>(constantPool.size)
    private val resolvedStrings = arrayOfNulls<String>(constantPool.size)

    val referencedClasses: Set<String> by lazy {
        val set = linkedSetOf<String>()
        for (entry in constantPool) {
            if (entry is CpEntry.ClassRef) {
                val utf = (constantPool.getOrNull(entry.nameIndex) as? CpEntry.Utf8)?.value
                if (utf != null) set.add(utf)
            }
        }
        set
    }

    fun getUtf8(index: Int): String = (constantPool.getOrNull(index) as? CpEntry.Utf8)?.value
        ?: error("Invalid UTF-8 constant pool index $index in $thisClass")

    fun getClassName(index: Int): String {
        resolvedClassNames.getOrNull(index)?.let { return it }
        val ref = constantPool.getOrNull(index) as? CpEntry.ClassRef
            ?: error("Invalid ClassRef at index $index in $thisClass")
        val name = getUtf8(ref.nameIndex)
        if (index in resolvedClassNames.indices) resolvedClassNames[index] = name
        return name
    }

    fun getStringCached(index: Int, stringIndex: Int): String {
        resolvedStrings.getOrNull(index)?.let { return it }
        val s = getUtf8(stringIndex)
        if (index in resolvedStrings.indices) resolvedStrings[index] = s
        return s
    }

    fun getMemberRef(index: Int): Triple<String, String, String> {
        val m = getMemberRefFast(index)
        return Triple(m.owner, m.name, m.descriptor)
    }

    fun getMemberRefFast(index: Int): ResolvedMemberRef {
        resolvedMembers.getOrNull(index)?.let { return it }
        val ref = constantPool.getOrNull(index) as? CpEntry.MemberRef
            ?: error("Invalid MemberRef at index $index in $thisClass")
        val owner = getClassName(ref.classIndex)
        val nat = constantPool.getOrNull(ref.nameAndTypeIndex) as? CpEntry.NameAndType
            ?: error("Invalid NameAndType at ${ref.nameAndTypeIndex}")
        val name = getUtf8(nat.nameIndex)
        val desc = getUtf8(nat.descriptorIndex)
        val parsed = DescriptorParser.parse(desc)
        val resolved = ResolvedMemberRef(
            owner = owner,
            name = name,
            descriptor = desc,
            paramCount = parsed.paramCount,
            paramSlotTypes = parsed.slotTypes,
            returnType = parsed.returnType,
            scopedFieldKey = "$owner#$name"
        )
        if (index in resolvedMembers.indices) resolvedMembers[index] = resolved
        return resolved
    }

    fun findMethod(name: String, descriptor: String): MethodInfo? =
        methodLookup["$name:$descriptor"]

    fun findField(name: String): FieldInfo? =
        fieldLookup[name]

    companion object {
        fun parse(bytes: ByteArray): ClassFile {
            val dis = DataInputStream(ByteArrayInputStream(bytes))
            val magic = dis.readInt()
            require(magic == 0xCAFEBABE.toInt()) { "Invalid class magic number" }
            val minor = dis.readUnsignedShort()
            val major = dis.readUnsignedShort()
            val cpCount = dis.readUnsignedShort()
            val cp = arrayOfNulls<CpEntry>(cpCount)

            var i = 1
            while (i < cpCount) {
                val tag = dis.readUnsignedByte()
                when (tag) {
                    1 -> cp[i] = CpEntry.Utf8(readModifiedUtf8(dis))
                    3 -> cp[i] = CpEntry.IntegerVal(dis.readInt())
                    4 -> cp[i] = CpEntry.FloatVal(dis.readFloat())
                    5 -> {
                        cp[i] = CpEntry.LongVal(dis.readLong())
                        cp[i + 1] = CpEntry.EmptySlot
                        i++
                    }
                    6 -> {
                        cp[i] = CpEntry.DoubleVal(dis.readDouble())
                        cp[i + 1] = CpEntry.EmptySlot
                        i++
                    }
                    7 -> cp[i] = CpEntry.ClassRef(dis.readUnsignedShort())
                    8 -> cp[i] = CpEntry.StringRef(dis.readUnsignedShort())
                    9, 10, 11 -> cp[i] = CpEntry.MemberRef(tag, dis.readUnsignedShort(), dis.readUnsignedShort())
                    12 -> cp[i] = CpEntry.NameAndType(dis.readUnsignedShort(), dis.readUnsignedShort())
                    15 -> cp[i] = CpEntry.MethodHandle(dis.readUnsignedByte(), dis.readUnsignedShort())
                    16 -> cp[i] = CpEntry.MethodType(dis.readUnsignedShort())
                    17, 18 -> cp[i] = CpEntry.DynamicRef(dis.readUnsignedShort(), dis.readUnsignedShort())
                    else -> error("Unsupported constant pool tag $tag at index $i")
                }
                i++
            }

            fun utf8(idx: Int): String = (cp[idx] as CpEntry.Utf8).value
            fun className(idx: Int): String = utf8((cp[idx] as CpEntry.ClassRef).nameIndex)

            val accessFlags = dis.readUnsignedShort()
            val thisClass = className(dis.readUnsignedShort())
            val superIdx = dis.readUnsignedShort()
            val superClass = if (superIdx == 0) null else className(superIdx)

            val ifCount = dis.readUnsignedShort()
            val interfaces = List(ifCount) { className(dis.readUnsignedShort()) }

            val fieldCount = dis.readUnsignedShort()
            val fields = ArrayList<FieldInfo>(fieldCount)
            repeat(fieldCount) {
                val fFlags = dis.readUnsignedShort()
                val fName = utf8(dis.readUnsignedShort())
                val fDesc = utf8(dis.readUnsignedShort())
                val attrCount = dis.readUnsignedShort()
                var constVal: Any? = null
                repeat(attrCount) {
                    val attrName = utf8(dis.readUnsignedShort())
                    val attrLen = dis.readInt()
                    if (attrName == "ConstantValue" && attrLen == 2) {
                        val cvIdx = dis.readUnsignedShort()
                        constVal = when (val entry = cp[cvIdx]) {
                            is CpEntry.IntegerVal -> entry.value
                            is CpEntry.FloatVal -> entry.value
                            is CpEntry.LongVal -> entry.value
                            is CpEntry.DoubleVal -> entry.value
                            is CpEntry.StringRef -> utf8(entry.stringIndex)
                            else -> null
                        }
                    } else {
                        skipFully(dis, attrLen)
                    }
                }
                fields.add(FieldInfo(fFlags, fName, fDesc, constVal))
            }

            val methodCount = dis.readUnsignedShort()
            val methods = ArrayList<MethodInfo>(methodCount)
            repeat(methodCount) {
                val mFlags = dis.readUnsignedShort()
                val mName = utf8(dis.readUnsignedShort())
                val mDesc = utf8(dis.readUnsignedShort())
                val attrCount = dis.readUnsignedShort()
                var maxStack = 0
                var maxLocals = 0
                var code = ByteArray(0)
                val exceptions = mutableListOf<ExceptionHandler>()

                repeat(attrCount) {
                    val attrName = utf8(dis.readUnsignedShort())
                    val attrLen = dis.readInt()
                    if (attrName == "Code") {
                        maxStack = dis.readUnsignedShort()
                        maxLocals = dis.readUnsignedShort()
                        val codeLen = dis.readInt()
                        code = ByteArray(codeLen)
                        dis.readFully(code)
                        val exLen = dis.readUnsignedShort()
                        repeat(exLen) {
                            val startPc = dis.readUnsignedShort()
                            val endPc = dis.readUnsignedShort()
                            val handlerPc = dis.readUnsignedShort()
                            val catchIdx = dis.readUnsignedShort()
                            val catchType = if (catchIdx == 0) null else className(catchIdx)
                            exceptions.add(ExceptionHandler(startPc, endPc, handlerPc, catchType))
                        }
                        val subAttrCount = dis.readUnsignedShort()
                        repeat(subAttrCount) {
                            dis.readUnsignedShort() // name
                            val subLen = dis.readInt()
                            skipFully(dis, subLen)
                        }
                    } else {
                        skipFully(dis, attrLen)
                    }
                }
                methods.add(MethodInfo(mFlags, mName, mDesc, maxStack, maxLocals, code, exceptions))
            }

            return ClassFile(
                minorVersion = minor,
                majorVersion = major,
                constantPool = cp,
                accessFlags = accessFlags,
                thisClass = thisClass,
                superClass = superClass,
                interfaces = interfaces,
                fields = fields,
                methods = methods
            )
        }

        private fun readModifiedUtf8(dis: DataInputStream): String {
            val utflen = dis.readUnsignedShort()
            val raw = ByteArray(utflen)
            dis.readFully(raw)
            return runCatching {
                val prefixed = ByteArray(utflen + 2)
                prefixed[0] = ((utflen ushr 8) and 0xFF).toByte()
                prefixed[1] = (utflen and 0xFF).toByte()
                System.arraycopy(raw, 0, prefixed, 2, utflen)
                DataInputStream(ByteArrayInputStream(prefixed)).readUTF()
            }.getOrElse {
                String(raw, Charsets.UTF_8)
            }
        }

        private fun skipFully(dis: DataInputStream, len: Int) {
            var remaining = len
            while (remaining > 0) {
                val skipped = dis.skipBytes(remaining)
                if (skipped <= 0) break
                remaining -= skipped
            }
        }
    }
}
