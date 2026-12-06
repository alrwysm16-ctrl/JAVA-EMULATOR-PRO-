package com.example.j2me.vm

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock

class VmObject(
    val className: String,
    val fields: HashMap<String, Any?> = hashMapOf(),
    var nativeObj: Any? = null
) {
    val monitorLock: ReentrantLock = ReentrantLock()
    val monitorCondition: Condition = monitorLock.newCondition()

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
    val monitorLock: ReentrantLock = ReentrantLock()
    val monitorCondition: Condition = monitorLock.newCondition()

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
            4, 8 -> VmArray("B", size, byteData = ByteArray(size))
            5 -> VmArray("C", size, intData = IntArray(size))
            9 -> VmArray("S", size, intData = IntArray(size))
            10 -> VmArray("I", size, intData = IntArray(size))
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
            is Float -> v.toFloat().toLong()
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

data class ParsedDescriptor(
    val paramCount: Int,
    val slotTypes: CharArray,
    val returnType: Char
)

object DescriptorParser {
    private val cache = ConcurrentHashMap<String, ParsedDescriptor>()

    fun parse(descriptor: String): ParsedDescriptor {
        cache[descriptor]?.let { return it }
        val end = descriptor.indexOf(')')
        val types = if (end <= 1) {
            CharArray(0)
        } else {
            val list = ArrayList<Char>(8)
            var idx = 1
            while (idx < end) {
                val c = descriptor[idx]
                when (c) {
                    'B', 'C', 'D', 'F', 'I', 'J', 'S', 'Z' -> {
                        list.add(c)
                        idx++
                    }
                    'L' -> {
                        list.add('L')
                        val semi = descriptor.indexOf(';', idx)
                        idx = if (semi >= 0) semi + 1 else end
                    }
                    '[' -> {
                        list.add('[')
                        while (idx < end && descriptor[idx] == '[') idx++
                        if (idx < end && descriptor[idx] == 'L') {
                            val semi = descriptor.indexOf(';', idx)
                            idx = if (semi >= 0) semi + 1 else end
                        } else {
                            idx++
                        }
                    }
                    else -> idx++
                }
            }
            list.toCharArray()
        }
        val ret = if (end >= 0 && end + 1 < descriptor.length) descriptor[end + 1] else 'V'
        val parsed = ParsedDescriptor(types.size, types, ret)
        cache[descriptor] = parsed
        return parsed
    }

    fun parameterCount(descriptor: String): Int = parse(descriptor).paramCount

    fun parameterSlotTypes(descriptor: String): List<Char> = parse(descriptor).slotTypes.toList()

    fun returnType(descriptor: String): Char = parse(descriptor).returnType
}
