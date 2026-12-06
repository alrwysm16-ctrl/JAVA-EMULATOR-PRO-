package com.example

import com.example.j2me.parser.JarPackageParser
import com.example.j2me.vm.ClassFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class J2meCoreUnitTest {

    @Test
    fun verifyAllTwelveCompiledJ2meJarsOnJvm() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        assertTrue("Assets games directory should exist", gamesDir.exists())
        val jars = gamesDir.listFiles { f -> f.extension == "jar" }?.toList().orEmpty()
        assertEquals(12, jars.size)

        for (jarFile in jars) {
            val parsed = JarPackageParser.parseJarBytes(jarFile.readBytes())
            assertTrue("Expected non-empty classes in ${jarFile.name}", parsed.classCount >= 2)
            val mainCls = parsed.manifest.mainClass
            assertNotNull("Main class missing in ${jarFile.name}", mainCls)
            val classBytes = parsed.classes[mainCls]
            assertNotNull("Main class bytecode missing for $mainCls", classBytes)
            val cf = ClassFile.parse(classBytes!!)
            assertEquals(mainCls, cf.thisClass)
            assertNotNull(cf.findMethod("startApp", "()V"))
        }
    }
}
