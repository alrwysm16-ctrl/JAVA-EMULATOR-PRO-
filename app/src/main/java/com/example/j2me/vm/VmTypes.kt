package com.example.j2me.vm

class VmObject(
    val className: String,
    val fields: HashMap<String, Any?> = hashMapOf(),
    var nativeObj: Any? = null
) {
    override fun toString(): String = "VmObject($className)"
}

class VmArray(
    val elementType: String,
    val size: Int,
    val intData: IntArray? = null,
    val longData: LongArray? = null,
    val floatData: FloatArray? = null,
    val doubleData: DoubleArray? = null,
    val byteData: ByteArray? = null,
    val refData: Array<Any?>? = null
) {
    fun getAt(index: Int): Any? = when {
        intData != null -> intData[index]
        byteData != null -> byteData[index].toInt()
        longData != null -> longData[index]
        floatData != null -> floatData[index]
        doubleData != null -> doubleData[index]
        refData != null -> refData[index]
        else -> null
    }

    fun setAt(index: Int, value: Any?) {
        when {
            intData != null -> intData[index] = toInt(value)
            byteData != null -> byteData[index] = toInt(value).toByte()
            longData != null -> longData[index] = toLong(value)
            floatData != null -> floatData[index] = toFloat(value)
            doubleData != null -> doubleData[index] = toDouble(value)
            refData != null -> refData[index] = value
        }
    }

    fun cloneArray(): VmArray = VmArray(
        elementType = elementType,
        size = size,
        intData = intData?.copyOf(),
        longData = longData?.copyOf(),
        floatData = floatData?.copyOf(),
        doubleData = doubleData?.copyOf(),
        byteData = byteData?.copyOf(),
        refData = refData?.copyOf()
    )

    companion object {
        fun primitive(atype: Int, size: Int): VmArray = when (atype) {
            4, 8 -> VmArray("B", size, byteData = ByteArray(size)) // boolean / byte
            5 -> VmArray("C", size, intData = IntArray(size)) // char
            9 -> VmArray("S", size, intData = IntArray(size)) // short
            10 -> VmArray("I", size, intData = IntArray(size)) // int
            6 -> VmArray("F", size, floatData = FloatArray(size))
            7 -> VmArray("D", size, doubleData = DoubleArray(size))
            11 -> VmArray("J", size, longData = LongArray(size))
            else -> VmArray("I", size, intData = IntArray(size))
        }

        fun references(type: String, size: Int): VmArray =
            VmArray(type, size, refData = arrayOfNulls(size))

        fun toInt(v: Any?): Int = when (v) {
            is Int -> v
            is Boolean -> if (v) 1 else 0
            is Byte -> v.toInt()
            is Short -> v.toInt()
            is Char -> v.code
            is Long -> v.toInt()
            is Float -> v.toInt()
            is Double -> v.toInt()
            else -> 0
        }

        fun toLong(v: Any?): Long = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Float -> v.toLong()
            is Double -> v.toLong()
            else -> 0L
        }

        fun toFloat(v: Any?): Float = when (v) {
            is Float -> v
            is Int -> v.toFloat()
            is Long -> v.toFloat()
            is Double -> v.toFloat()
            else -> 0f
        }

        fun toDouble(v: Any?): Double = when (v) {
            is Double -> v
            is Int -> v.toDouble()
            is Long -> v.toDouble()
            is Float -> v.toDouble()
            else -> 0.0
        }
    }
}

class VmThrownException(val vmThrowable: Any?) : RuntimeException("VM Thrown: $vmThrowable")

class VmStoppedException : RuntimeException("VM Stopped")

object DescriptorParser {
    fun parameterCount(descriptor: String): Int {
        val end = descriptor.indexOf(')')
        if (end <= 1) return 0
        var idx = 1
        var count = 0
        while (idx < end) {
            when (descriptor[idx]) {
                'B', 'C', 'D', 'F', 'I', 'J', 'S', 'Z' -> {
                    count++
                    idx++
                }
                'L' -> {
                    count++
                    idx = descriptor.indexOf(';', idx) + 1
                }
                '[' -> {
                    while (idx < end && descriptor[idx] == '[') idx++
                    if (descriptor[idx] == 'L') {
                        idx = descriptor.indexOf(';', idx) + 1
                    } else {
                        idx++
                    }
                    count++
                }
                else -> idx++
            }
        }
        return count
    }

    fun isCategory2Slot(descriptor: String, paramIndex: Int): Boolean {
        // Not needed when stack stores boxed/typed elements 1-to-1,
        // EXCEPT local variable slots for J/D occupy 2 slots in Java bytecode!
        return false
    }

    fun parameterSlotTypes(descriptor: String): List<Char> {
        val end = descriptor.indexOf(')')
        if (end <= 1) return emptyList()
        val types = mutableListOf<Char>()
        var idx = 1
        while (idx < end) {
            val c = descriptor[idx]
            when (c) {
                'B', 'C', 'D', 'F', 'I', 'J', 'S', 'Z' -> {
                    types.add(c)
                    idx++
                }
                'L' -> {
                    types.add('L')
                    idx = descriptor.indexOf(';', idx) + 1
                }
                '[' -> {
                    types.add('[')
                    while (idx < end && descriptor[idx] == '[') idx++
                    if (descriptor[idx] == 'L') {
                        idx = descriptor.indexOf(';', idx) + 1
                    } else {
                        idx++
                    }
                }
                else -> idx++
            }
        }
        return types
    }

    fun returnType(descriptor: String): Char {
        val end = descriptor.indexOf(')')
        return if (end >= 0 && end + 1 < descriptor.length) descriptor[end + 1] else 'V'
    }
}
