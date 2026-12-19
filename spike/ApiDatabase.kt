package dev.marzahn.gloriana.detekt

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

class ApiDatabase private constructor(private val classes: Map<String, ApiClass>) {
  fun classSince(jvmName: String): Double? = classes[jvmName]?.since

  fun memberSince(jvmName: String, member: String): Double? = memberSince(jvmName, member, mutableSetOf())

  fun knows(jvmName: String): Boolean = jvmName in classes

  private fun memberSince(jvmName: String, member: String, visited: MutableSet<String>): Double? {
    if (!visited.add(jvmName)) return null
    val apiClass = classes[jvmName] ?: return null
    return apiClass.members[member]
      ?: apiClass.supertypes.firstNotNullOfOrNull { memberSince(it, member, visited) }
  }

  class ApiClass(val since: Double, val members: Map<String, Double>, val supertypes: List<String>)

  private class Handler : DefaultHandler() {
    val classes = HashMap<String, ApiClass>()
    private var name = ""
    private var since = 1.0
    private var members = HashMap<String, Double>()
    private var supertypes = ArrayList<String>()

    override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
      when (qName) {
        "class" -> {
          name = attributes.getValue("name")
          since = attributes.since() ?: 1.0
          members = HashMap()
          supertypes = ArrayList()
        }
        "method", "field" -> {
          val member = attributes.getValue("name").substringBefore('(')
          val memberSince = attributes.since() ?: since
          members.merge(member, memberSince, ::minOf)
        }
        "extends", "implements" -> supertypes += attributes.getValue("name")
      }
    }

    override fun endElement(uri: String?, localName: String?, qName: String) {
      if (qName == "class") classes[name] = ApiClass(since, members, supertypes)
    }

    private fun Attributes.since() = getValue("since")?.toDoubleOrNull()
  }

  companion object {
    private val loaded = ConcurrentHashMap<String, ApiDatabase>()

    fun load(path: String): ApiDatabase = loaded.computeIfAbsent(path) { parse(File(it)) }

    private fun parse(file: File): ApiDatabase {
      val handler = Handler()
      SAXParserFactory.newInstance().newSAXParser().parse(file, handler)
      return ApiDatabase(handler.classes)
    }
  }
}
