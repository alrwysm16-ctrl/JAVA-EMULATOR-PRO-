package com.example.j2me.midp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

class RecordStoreInstance(
    val name: String,
    private val file: File
) {
    private val records = linkedMapOf<Int, ByteArray>()
    private var nextId = 1

    init {
        loadFromDisk()
    }

    @Synchronized
    fun addRecord(data: ByteArray?, offset: Int, numBytes: Int): Int {
        val slice = if (data == null || numBytes <= 0) ByteArray(0)
        else data.copyOfRange(offset, (offset + numBytes).coerceAtMost(data.size))
        val id = nextId++
        records[id] = slice
        saveToDisk()
        return id
    }

    @Synchronized
    fun setRecord(recordId: Int, data: ByteArray?, offset: Int, numBytes: Int) {
        val slice = if (data == null || numBytes <= 0) ByteArray(0)
        else data.copyOfRange(offset, (offset + numBytes).coerceAtMost(data.size))
        records[recordId] = slice
        if (recordId >= nextId) nextId = recordId + 1
        saveToDisk()
    }

    @Synchronized
    fun getRecord(recordId: Int): ByteArray? = records[recordId]?.copyOf()

    @Synchronized
    fun deleteRecord(recordId: Int) {
        records.remove(recordId)
        saveToDisk()
    }

    @Synchronized
    fun getNumRecords(): Int = records.size

    @Synchronized
    fun getRecordIds(): IntArray = records.keys.toIntArray()

    @Synchronized
    fun getSize(): Int = records.values.sumOf { it.size }

    @Synchronized
    fun snapshot(): Map<Int, ByteArray> = records.mapValues { it.value.copyOf() }

    @Synchronized
    fun restore(data: Map<Int, ByteArray>) {
        records.clear()
        records.putAll(data.mapValues { it.value.copyOf() })
        nextId = (records.keys.maxOrNull() ?: 0) + 1
        saveToDisk()
    }

    private fun loadFromDisk() {
        if (!file.exists()) return
        runCatching {
            DataInputStream(ByteArrayInputStream(file.readBytes())).use { dis ->
                nextId = dis.readInt()
                val count = dis.readInt()
                repeat(count) {
                    val id = dis.readInt()
                    val len = dis.readInt()
                    val bytes = ByteArray(len)
                    dis.readFully(bytes)
                    records[id] = bytes
                }
            }
        }
    }

    private fun saveToDisk() {
        file.parentFile?.mkdirs()
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { dos ->
            dos.writeInt(nextId)
            dos.writeInt(records.size)
            for ((id, bytes) in records) {
                dos.writeInt(id)
                dos.writeInt(bytes.size)
                dos.write(bytes)
            }
        }
        file.writeBytes(baos.toByteArray())
    }
}

class RecordStoreManager(private val rmsRootDir: File) {
    private val stores = hashMapOf<String, RecordStoreInstance>()

    @Synchronized
    fun open(name: String, createIfNecessary: Boolean): RecordStoreInstance? {
        val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        stores[safeName]?.let { return it }
        val file = File(rmsRootDir, "$safeName.rms")
        if (!file.exists() && !createIfNecessary) return null
        return RecordStoreInstance(safeName, file).also { stores[safeName] = it }
    }

    @Synchronized
    fun delete(name: String) {
        val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        stores.remove(safeName)
        File(rmsRootDir, "$safeName.rms").delete()
    }

    @Synchronized
    fun listStores(): Array<String> {
        val files = rmsRootDir.listFiles { f -> f.extension == "rms" } ?: emptyArray()
        return files.map { it.nameWithoutExtension }.toTypedArray()
    }

    @Synchronized
    fun exportAll(): Map<String, Map<Int, ByteArray>> {
        val result = linkedMapOf<String, Map<Int, ByteArray>>()
        for (name in listStores()) {
            open(name, false)?.let { result[name] = it.snapshot() }
        }
        return result
    }

    @Synchronized
    fun importAll(data: Map<String, Map<Int, ByteArray>>) {
        for ((name, records) in data) {
            open(name, true)?.restore(records)
        }
    }
}
