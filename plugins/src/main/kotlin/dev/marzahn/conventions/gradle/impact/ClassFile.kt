package dev.marzahn.conventions.gradle.impact

import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import org.objectweb.asm.tree.ClassNode

private val DESCRIPTOR_IN_TEXT = Regex("""L([^;<>()\[\s]+);""")
private val SMAP_CLASS = Regex("""^\+ \d+ .+\n(.+)$""", RegexOption.MULTILINE)

internal class ClassFile(
    val name: String,
    val sourceFile: String?,
    val usedClasses: Set<String>,
    val sharedConstants: Set<String>,
) {
    val topLevelName: String = name.substringBefore('$')

    val enclosingName: String? = name.substringBeforeLast('$', missingDelimiterValue = "").ifEmpty { null }

    companion object {
        fun read(bytes: ByteArray): ClassFile {
            val usedClasses = UsedClasses()
            val node = ClassNode()
            ClassReader(bytes).accept(ClassRemapper(node, usedClasses), ClassReader.SKIP_FRAMES)
            val smapClasses = SMAP_CLASS.findAll(node.sourceDebug.orEmpty()).map { it.groupValues[1] }.toList()
            val classAsWritten = smapClasses.firstOrNull() ?: node.name
            return ClassFile(
                name = node.name,
                sourceFile = node.sourceFile?.let { sourceFileName(classAsWritten.substringBeforeLast('/', ""), it) },
                usedClasses = usedClasses.names + smapClasses - node.name,
                sharedConstants = node.fields
                    .filter { it.value != null && it.access and Opcodes.ACC_PRIVATE == 0 }
                    .mapTo(mutableSetOf()) { it.name },
            )
        }
    }
}

private class UsedClasses : Remapper(Opcodes.ASM9) {
    val names = mutableSetOf<String>()

    override fun map(internalName: String): String {
        names += internalName
        return internalName
    }

    override fun mapValue(value: Any?): Any? {
        if (value is String) addClassesNamedIn(value)
        return super.mapValue(value)
    }

    private fun addClassesNamedIn(text: String) {
        names += text.replace('.', '/')
        DESCRIPTOR_IN_TEXT.findAll(text).mapTo(names) { it.groupValues[1] }
    }
}
