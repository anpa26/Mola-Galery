package id.mola.galery.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import id.mola.galery.R
import java.io.File

data class AppFontOption(val id: String, val name: String, val family: FontFamily)

private fun bundled(regular: Int, semibold: Int, bold: Int) = FontFamily(
    Font(regular, FontWeight.Normal),
    Font(regular, FontWeight.Medium),
    Font(semibold, FontWeight.SemiBold),
    Font(bold, FontWeight.Bold)
)

val AppFontOptions = listOf(
    AppFontOption("system", "System Default", FontFamily.Default),
    AppFontOption("inter", "Inter", bundled(R.font.inter_regular, R.font.inter_semibold, R.font.inter_bold)),
    AppFontOption("plus_jakarta_sans", "Plus Jakarta Sans", bundled(R.font.plus_jakarta_sans_regular, R.font.plus_jakarta_sans_semibold, R.font.plus_jakarta_sans_bold)),
    AppFontOption("manrope", "Manrope", bundled(R.font.manrope_regular, R.font.manrope_semibold, R.font.manrope_bold)),
    AppFontOption("dm_sans", "DM Sans", bundled(R.font.dm_sans_regular, R.font.dm_sans_semibold, R.font.dm_sans_bold)),
    AppFontOption("nunito", "Nunito", bundled(R.font.nunito_regular, R.font.nunito_semibold, R.font.nunito_bold)),
    AppFontOption("quicksand", "Quicksand", bundled(R.font.quicksand_regular, R.font.quicksand_semibold, R.font.quicksand_bold)),
    AppFontOption("poppins", "Poppins", bundled(R.font.poppins_regular, R.font.poppins_semibold, R.font.poppins_bold)),
    AppFontOption("jetbrains_mono", "JetBrains Mono", bundled(R.font.jetbrains_mono_regular, R.font.jetbrains_mono_semibold, R.font.jetbrains_mono_bold))
)

fun customFontsDir(context: Context): File = File(context.filesDir, "fonts").apply { mkdirs() }

fun isValidFontFile(file: File): Boolean =
    file.isFile && file.length() > 0 && runCatching { Typeface.createFromFile(file) }.isSuccess

fun customFontOptions(context: Context): List<AppFontOption> =
    customFontsDir(context).listFiles()
        ?.filter { it.extension.lowercase() in setOf("ttf", "otf") && isValidFontFile(it) }
        ?.sortedBy { it.name.lowercase() }
        ?.map { file ->
            AppFontOption(
                id = "custom:" + file.name,
                name = file.nameWithoutExtension.replace('_', ' ').replace('-', ' '),
                family = FontFamily(
                    Font(file, FontWeight.Normal),
                    Font(file, FontWeight.Medium),
                    Font(file, FontWeight.SemiBold),
                    Font(file, FontWeight.Bold)
                )
            )
        } ?: emptyList()

fun deleteCustomFont(context: Context, id: String): Boolean {
    if (!id.startsWith("custom:")) return false
    val name = id.removePrefix("custom:")
    if (name.isBlank() || name.contains('/') || name.contains('\\')) return false
    val deleted = File(customFontsDir(context), name).delete()
    if (deleted && cachedCustomId == id) {
        cachedCustomId = null
        cachedCustomStamp = 0L
        cachedCustomFamily = null
    }
    return deleted
}

private var cachedCustomId: String? = null
private var cachedCustomStamp: Long = 0L
private var cachedCustomFamily: FontFamily? = null

fun appFontFamily(context: Context, id: String): FontFamily {
    AppFontOptions.firstOrNull { it.id == id }?.let { return it.family }
    if (!id.startsWith("custom:")) return FontFamily.Default
    val file = File(customFontsDir(context), id.removePrefix("custom:"))
    if (!isValidFontFile(file)) return FontFamily.Default
    val stamp = file.lastModified() xor file.length()
    if (cachedCustomId == id && cachedCustomStamp == stamp) {
        cachedCustomFamily?.let { return it }
    }
    val family = FontFamily(
        Font(file, FontWeight.Normal),
        Font(file, FontWeight.Medium),
        Font(file, FontWeight.SemiBold),
        Font(file, FontWeight.Bold)
    )
    cachedCustomId = id
    cachedCustomStamp = stamp
    cachedCustomFamily = family
    return family
}
