package eu.kanade.tachiyomi.ui.anime

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import eu.kanade.tachiyomi.data.anime.AnimeLibrary
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR

/**
 * Plays the videos of one series from the anime library, one after the other.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : BaseActivity() {

    private val library: AnimeLibrary by lazy { appGraph.animeLibrary }

    private lateinit var playerView: PlayerView
    private lateinit var titleView: TextView
    private lateinit var skipButton: Button

    private var player: ExoPlayer? = null
    private var series: AnimeLibrary.Series? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createViews()
        hideSystemBars()

        val seriesName = intent.getStringExtra(EXTRA_SERIES)
        val episodeKey = savedInstanceState?.getString(EXTRA_EPISODE) ?: intent.getStringExtra(EXTRA_EPISODE)
        lifecycleScope.launch {
            val loaded = seriesName?.let { library.getSeries(it) }
            val index = loaded?.episodes?.indexOfFirst { it.key == episodeKey } ?: -1
            if (loaded == null || index < 0) {
                toast(MR.strings.riwaq_video_missing)
                finish()
                return@launch
            }
            start(loaded, index)
        }
    }

    private fun createViews() {
        val padding = (16 * resources.displayMetrics.density).toInt()
        playerView = PlayerView(this).apply {
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
            setShowSubtitleButton(true)
            setControllerVisibilityListener(
                PlayerView.ControllerVisibilityListener { visibility ->
                    titleView.visibility = visibility
                    skipButton.visibility = visibility
                },
            )
        }
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            maxLines = 1
            setPadding(padding, padding, padding, padding)
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
        }
        skipButton = Button(this).apply {
            text = stringResource(MR.strings.riwaq_skip_opening)
            setOnClickListener { player?.let { it.seekTo(it.currentPosition + OPENING_LENGTH) } }
        }
        val root = FrameLayout(this).apply {
            addView(playerView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(titleView, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
            addView(
                skipButton,
                FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                    setMargins(padding, padding, padding, padding)
                },
            )
        }
        setContentView(root)
    }

    private fun start(loaded: AnimeLibrary.Series, index: Int) {
        series = loaded
        val watched = library.getSaved().watched[loaded.episodes[index].key]
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        val exoPlayer = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SEEK_STEP)
            .setSeekForwardIncrementMs(SEEK_STEP)
            .build()
        player = exoPlayer
        playerView.player = exoPlayer
        exoPlayer.addListener(listener)
        exoPlayer.setMediaItems(loaded.episodes.map(::toMediaItem), index, watched?.position ?: 0L)
        exoPlayer.prepare()
        exoPlayer.play()
        showTitle()

        lifecycleScope.launch {
            while (isActive) {
                delay(SAVE_INTERVAL)
                if (player?.isPlaying == true) savePosition()
            }
        }
    }

    private fun toMediaItem(episode: AnimeLibrary.Episode): MediaItem {
        val subtitles = episode.subtitles.mapIndexed { index, subtitle ->
            val type = when (subtitle.type) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "vtt" -> MimeTypes.TEXT_VTT
                else -> MimeTypes.TEXT_SSA
            }
            MediaItem.SubtitleConfiguration.Builder(subtitle.uri)
                .setMimeType(type)
                .setSelectionFlags(if (index == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        return MediaItem.Builder()
            .setMediaId(episode.key)
            .setUri(episode.uri)
            .setSubtitleConfigurations(subtitles)
            .build()
    }

    private val listener = object : Player.Listener {
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) return
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) finished(oldPosition.mediaItemIndex)
            showTitle()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                player?.let { finished(it.currentMediaItemIndex) }
                finish()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            logcat(LogPriority.ERROR, error) { "Playback failed" }
            toast(MR.strings.riwaq_video_failed)
            finish()
        }
    }

    private fun showTitle() {
        val current = player ?: return
        val episode = series?.episodes?.getOrNull(current.currentMediaItemIndex) ?: return
        titleView.text = episode.number
            ?.let { "${series?.name}, ${stringResource(MR.strings.riwaq_episode_number, it)}" }
            ?: episode.fileName
    }

    private fun finished(index: Int) {
        val current = series ?: return
        val episode = current.episodes.getOrNull(index) ?: return
        library.onFinished(current, episode)
    }

    private fun savePosition() {
        val current = player ?: return
        val loaded = series ?: return
        val episode = loaded.episodes.getOrNull(current.currentMediaItemIndex) ?: return
        val position = current.currentPosition
        val duration = current.duration
        if (duration <= 0 || current.playbackState == Player.STATE_ENDED) return
        // The credits don't have to be watched
        if (position >= duration * FINISHED_AT) {
            if (library.getSaved().watched[episode.key]?.let { it.done && it.position == 0L } != true) {
                library.onFinished(loaded, episode)
            }
        } else {
            library.rememberPosition(episode, position, duration)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        player?.currentMediaItem?.let { outState.putString(EXTRA_EPISODE, it.mediaId) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying != true) return
        try {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        } catch (e: IllegalStateException) {
            logcat(LogPriority.WARN, e) { "Picture in picture is not available" }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        playerView.useController = !isInPictureInPictureMode
        if (isInPictureInPictureMode) playerView.hideController()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStop() {
        super.onStop()
        savePosition()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        playerView.player = null
        player?.release()
        player = null
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        private const val EXTRA_SERIES = "series"
        private const val EXTRA_EPISODE = "episode"
        private const val SEEK_STEP = 10_000L
        private const val OPENING_LENGTH = 85_000L
        private const val SAVE_INTERVAL = 5_000L
        private const val FINISHED_AT = 0.92

        fun newIntent(context: Context, series: String, episode: String): Intent {
            return Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_SERIES, series)
                .putExtra(EXTRA_EPISODE, episode)
        }
    }
}
