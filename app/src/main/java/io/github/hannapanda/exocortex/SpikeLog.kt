package io.github.hannapanda.exocortex

import android.content.Context
import android.util.Log
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Evidence log for spike #1.
 *
 * Records only technical metadata (entry point, flags, lock state, which assist
 * data types exist). It never records user input, screen text or screenshots.
 */
object SpikeLog {
    const val TAG = "ExoSpike"
    private const val FILE_NAME = "spike-events.log"
    private const val MAX_LINES = 500
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    @Synchronized
    fun event(context: Context, event: String, vararg details: Pair<String, Any?>) {
        val detailText = details.joinToString(" ") { (key, value) -> "$key=$value" }
        val line = "${LocalDateTime.now().format(timeFormat)} | $event | $detailText".trimEnd()
        Log.i(TAG, line)
        val file = file(context)
        val lines = if (file.exists()) file.readLines() else emptyList()
        file.writeText((lines + line).takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
    }

    @Synchronized
    fun read(context: Context): List<String> {
        val file = file(context)
        return if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()
    }

    @Synchronized
    fun clear(context: Context) {
        file(context).delete()
    }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)
}
