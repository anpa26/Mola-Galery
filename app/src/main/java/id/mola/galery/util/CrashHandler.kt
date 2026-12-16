package id.mola.galery.util

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

fun crashFile(context: Context): File = File(context.filesDir, "crash.txt")

fun installCrashHandler(context: Context) {
    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { utas, galat ->
        runCatching {
            val writer = StringWriter()
            galat.printStackTrace(PrintWriter(writer))
            crashFile(context).writeText(writer.toString())
        }
        previousHandler?.uncaughtException(utas, galat)
    }
}
