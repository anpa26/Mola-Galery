/*
 * Vendored from Kyant0/AndroidLiquidGlass (backdrop), Copyright 2025 Kyant0,
 * Apache License 2.0 — https://github.com/Kyant0/AndroidLiquidGlass
 * Package renamed; expect/actual merged to Android; see THIRD_PARTY_NOTICES.md.
 */
package id.mola.galery.ui.glass.backdrop

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast

@ChecksSdkIntAtLeast(Build.VERSION_CODES.S)
fun isRenderEffectSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@ChecksSdkIntAtLeast(Build.VERSION_CODES.TIRAMISU)
fun isRuntimeShaderSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
