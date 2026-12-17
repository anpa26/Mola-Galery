package id.mola.galery.data

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

object LiveWallpaper {
    fun file(context: Context): File = File(File(context.filesDir, "wallpaper"), "video.mp4")

    fun prepare(context: Context, uri: Uri, loop: Boolean): Boolean {
        return runCatching {
            val target = file(context)
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "video.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: error("empty")
            if (target.exists()) target.delete()
            check(temp.renameTo(target))
            context.getSharedPreferences("mola", Context.MODE_PRIVATE)
                .edit().putBoolean("wallpaper_loop", loop).apply()
            true
        }.getOrDefault(false)
    }

    fun launchPreview(context: Context) {
        val component = ComponentName(context, LiveWallpaperService::class.java)
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_SET_WALLPAPER))
                }
            }
    }
}

class LiveWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = VideoEngine()

    inner class VideoEngine : Engine() {
        private var player: ExoPlayer? = null
        private var visible = false

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            startPlayer(holder)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            player?.setVideoSurface(holder.surface)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                if (player == null) {
                    startPlayer(surfaceHolder)
                } else {
                    val loop = getSharedPreferences("mola", Context.MODE_PRIVATE)
                        .getBoolean("wallpaper_loop", true)
                    if (!loop && player?.playbackState == Player.STATE_ENDED) {
                        player?.seekTo(0)
                    }
                    player?.play()
                }
            } else {
                player?.pause()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            player?.setVideoSurface(null)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            player?.release()
            player = null
            super.onDestroy()
        }

        private fun startPlayer(holder: SurfaceHolder) {
            val videoFile = LiveWallpaper.file(this@LiveWallpaperService)
            if (!videoFile.isFile) return
            val loop = getSharedPreferences("mola", Context.MODE_PRIVATE)
                .getBoolean("wallpaper_loop", true)
            player?.release()
            player = ExoPlayer.Builder(this@LiveWallpaperService).build().apply {
                volume = 0f
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                setVideoSurface(holder.surface)
                setMediaItem(MediaItem.fromUri(Uri.fromFile(videoFile)))
                prepare()
                if (visible || isPreview) play()
            }
        }
    }
}
