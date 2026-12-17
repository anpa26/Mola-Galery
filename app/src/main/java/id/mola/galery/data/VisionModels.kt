package id.mola.galery.data

import android.graphics.RectF

data class DetectedFace(
    val box: RectF,
    val score: Float,
    val landmarks: FloatArray? = null
)

data class DetectedPet(
    val box: RectF,
    val score: Float,
    val dog: Boolean,
    val classId: Int = if (dog) 17 else 16
)

data class DetectedObject(val box: RectF, val score: Float, val classId: Int)

val CLIP_CATEGORIES = listOf(
    "real_person", "anime", "screenshot", "real_animal", "illustration",
    "food", "landscape", "document", "toy", "statue"
)
