package dev.marzahn.conventions.rules

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

internal class ApiDatabase private constructor() : DefaultHandler() {
    private class PlatformClass(val since: Double) {
        val members = mutableMapOf<String, Double>()
        val parents = mutableMapOf<String, Double>()
    }

    private val classes = HashMap<String, PlatformClass>()
    private lateinit var current: PlatformClass

    override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
        val name = attributes.getValue("name") ?: return
        val since = attributes.getValue("since")?.toDouble()
        when (qName) {
            "class" -> {
                current = PlatformClass(since ?: 1.0)
                classes[name] = current
            }
            "method", "field" -> current.members[name] = since ?: current.since
            "extends", "implements" -> current.parents[name] = since ?: current.since
        }
    }

    operator fun contains(owner: String) = owner in classes

    fun since(owner: String, signature: String): Double? {
        val type = classes[owner] ?: return null
        val direct = type.members[signature]
        return when {
            direct != null -> maxOf(type.since, direct)
            signature.startsWith("<init>") -> null
            else -> type.parents.mapNotNull { (parent, edge) ->
                since(parent, signature)?.let { maxOf(type.since, edge, it) }
            }.minOrNull()
        }
    }

    companion object {
        private data class Revision(val file: File, val key: Any?, val modified: FileTime, val size: Long)
        private var cached: Pair<Revision, ApiDatabase>? = null

        @Synchronized
        fun load(path: String): ApiDatabase {
            val file = File(path).absoluteFile
            val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            val revision = Revision(file, attrs.fileKey(), attrs.lastModifiedTime(), attrs.size())
            cached?.takeIf { it.first == revision }?.let { return it.second }
            val factory = SAXParserFactory.newInstance()
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            val database = ApiDatabase()
            factory.newSAXParser().parse(file, database)
            cached = revision to database
            return database
        }
    }
}
