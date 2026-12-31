package com.emilioeh.cudo

import org.jacoco.core.analysis.Analyzer
import org.jacoco.core.analysis.CoverageBuilder
import org.jacoco.core.analysis.ICounter
import org.jacoco.core.data.ExecutionDataReader
import org.jacoco.core.data.ExecutionDataStore
import org.jacoco.core.data.SessionInfoStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Which lines of the app's own code ran since the last time it was asked. */
object NightTrace {
    private val dump = File(System.getProperty("night.classes")!!)

    @JvmStatic fun take(): JSONObject {
        val server = Class.forName("java.lang.management.ManagementFactory").getMethod("getPlatformMBeanServer").invoke(null)
        val name = Class.forName("javax.management.ObjectName")
        val ask = Class.forName("javax.management.MBeanServer")
            .getMethod("invoke", name, String::class.java, Array<Any>::class.java, Array<String>::class.java)
        val bytes = ask.invoke(server, name.getConstructor(String::class.java).newInstance("org.jacoco:type=Runtime"), "getExecutionData", arrayOf<Any>(true), arrayOf("boolean")) as ByteArray
        val store = ExecutionDataStore()
        ExecutionDataReader(bytes.inputStream()).apply {
            setSessionInfoVisitor(SessionInfoStore())
            setExecutionDataVisitor(store)
        }.read()
        val cover = CoverageBuilder()
        val analyzer = Analyzer(store, cover)
        store.contents.filter { it.hasHits() && "/Night" !in it.name }.forEach { d ->
            val f = File(dump, "%s.%016x.class".format(d.name, d.id))
            if (f.isFile) runCatching { analyzer.analyzeClass(f.readBytes(), d.name) }
        }
        val out = JSONObject()
        cover.sourceFiles.forEach { s ->
            val ran = (s.firstLine..s.lastLine).filter { s.getLine(it).status and ICounter.PARTLY_COVERED != 0 && s.getLine(it).instructionCounter.coveredCount > 0 }
            if (ran.isNotEmpty()) out.put(s.packageName + "/" + s.name, JSONArray(ran))
        }
        return out
    }
}
