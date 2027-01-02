package com.stalkerott.firetv

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.data.DiagnosticsLog
import com.stalkerott.firetv.data.StalkerClient
import com.stalkerott.firetv.data.StalkerException
import com.stalkerott.firetv.model.ChannelItem
import com.stalkerott.firetv.model.EpisodeItem
import com.stalkerott.firetv.model.NowNextProgram
import com.stalkerott.firetv.model.ResolvedStream
import com.stalkerott.firetv.ui.components.stripChannelPrefix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private data class TrackOption(
        val title: String,
        val detail: String,
        val isSelected: Boolean,
        val group: Tracks.Group? = null,
        val trackIndex: Int = -1,
        val isOffOption: Boolean = false
    )

    private lateinit var repository: CatalogRepository

    private lateinit var playerView: PlayerView
    private lateinit var bufferingIndicator: ProgressBar
    private lateinit var seekPreviewOverlay: LinearLayout
    private lateinit var seekPreviewProgress: ProgressBar
    private lateinit var seekPreviewPosition: TextView
    private lateinit var seekPreviewDuration: TextView
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var loadingTitle: TextView
    private lateinit var seekFeedback: TextView
    private lateinit var reconnectPill: LinearLayout
    private lateinit var reconnectStatusText: TextView
    private lateinit var zapBanner: LinearLayout
    private lateinit var zapChannelNumber: TextView
    private lateinit var zapChannelName: TextView
    private lateinit var zapNowPlaying: TextView
    private lateinit var hudOverlay: LinearLayout
    private lateinit var badgeLive: TextView
    private lateinit var badgeTimePill: TextView
    private lateinit var playerTitle: TextView
    private lateinit var playerSubtitle: TextView
    private lateinit var playerStateBadge: TextView
    private lateinit var playerSeekBarContainer: FrameLayout
    private lateinit var playerProgressBar: ProgressBar
    private lateinit var playerPosition: TextView
    private lateinit var playerDuration: TextView
    private lateinit var focusedLabelContainer: FrameLayout
    private lateinit var focusedControlLabel: TextView
    private lateinit var hudControlsRow: LinearLayout
    private lateinit var btnChannelList: ImageButton
    private lateinit var btnLastChannel: ImageButton
    private lateinit var btnPrevChannel: ImageButton
    private lateinit var btnRewind: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNextChannel: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnAudio: ImageButton
    private lateinit var btnSubtitles: ImageButton
    private lateinit var btnAspect: ImageButton
    private lateinit var btnFavorite: ImageButton
    private lateinit var trackPickerOverlay: FrameLayout
    private lateinit var trackPickerTitle: TextView
    private lateinit var trackPickerCount: TextView
    private lateinit var trackPickerScroll: ScrollView
    private lateinit var trackPickerList: LinearLayout
    private lateinit var trackPickerEmptyHint: TextView
    private lateinit var channelListOverlay: FrameLayout
    private lateinit var channelListTitle: TextView
    private lateinit var channelListCount: TextView
    private lateinit var channelListScroll: ScrollView
    private lateinit var channelListItems: LinearLayout
    private lateinit var channelListEmpty: TextView
    private lateinit var upNextOverlay: LinearLayout
    private lateinit var upNextBadge: TextView
    private lateinit var upNextCountdown: TextView
    private lateinit var upNextTitle: TextView
    private lateinit var btnUpNextPlay: Button
    private lateinit var btnUpNextDismiss: Button
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorCodeBadge: TextView
    private lateinit var errorMessage: TextView
    private lateinit var errorHint: TextView
    private lateinit var btnRetry: Button
    private lateinit var btnNextChannelError: Button
    private lateinit var btnClose: Button

    private var exoPlayer: ExoPlayer? = null
    private var resolveJob: Job? = null
    private var zapDrainJob: Job? = null
    private var zapCommitJob: Job? = null
    private var liveRetryJob: Job? = null
    private var progressSyncJob: Job? = null
    private var hudTickJob: Job? = null
    private var watchdogJob: Job? = null
    private var favoriteJob: Job? = null
    private var channelDrawerJob: Job? = null
    private var upNextLookupJob: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeProfileId: Long = 1L
    private var currentItemType: String = "live"
    private var currentExternalId: String = ""
    private var currentCmd: String? = null
    private var currentCategoryId: String? = null
    private var currentEpisodeNum: Int? = null
    private var currentSeasonNum: Int? = null
    private var currentSeriesExternalId: String = ""
    private var currentTitle: String = ""
    private var currentSubtitle: String = ""
    private var currentPoster: String = ""
    private var currentChannelNumber: Int? = null
    private var currentLiveProgram: NowNextProgram? = null
    private var isCurrentFavorite: Boolean = false
    private var nextEpisode: EpisodeItem? = null
    private var upNextDismissed: Boolean = false

    private val pendingZapSteps = ArrayDeque<Int>()
    private var pendingZapChannel: ChannelItem? = null

    private var aspectModeIndex: Int = 0
    private var pickerReturnFocusView: View? = null
    private var channelDrawerReturnFocusView: View? = null
    private var accumulatedSeekSec: Long = 0L
    private var lastSeekEventMs: Long = 0L
    private var consecutiveSeekTaps: Int = 0
    private var lastSeekDirection: Int = 0

    private var playbackGeneration: Long = 0L
    private var retriedAsHls: Boolean = false
    private var liveRetryAttempt: Int = 0
    private var consecutiveLiveLagCount: Int = 0
    private var hasPlaybackStarted: Boolean = false
    private var liveHistoryRecorded: Boolean = false
    private var isExiting: Boolean = false
    private var wasStoppedInBackground: Boolean = false
    private var pausedAtMs: Long? = null
    private var vodLinkRecoveryAttempted = false
    private var lastKnownPositionSec: Long = 0L
    private var lastKnownDurationSec: Long = 0L

    private var suppressNextOkActionUp: Boolean = false
    private var suppressNextBackActionUp: Boolean = false

    private val isLive: Boolean
        get() = currentItemType.equals("live", ignoreCase = true)

    private val isHudVisible: Boolean
        get() = hudOverlay.visibility == View.VISIBLE

    private val isTrackPickerVisible: Boolean
        get() = trackPickerOverlay.visibility == View.VISIBLE

    private val isChannelListVisible: Boolean
        get() = channelListOverlay.visibility == View.VISIBLE

    private val isUpNextVisible: Boolean
        get() = upNextOverlay.visibility == View.VISIBLE

    private val hideHudRunnable = Runnable {
        if (exoPlayer?.isPlaying == true && !isTrackPickerVisible && !isChannelListVisible) {
            hideHud()
        }
    }

    private val hideSeekFeedbackRunnable = Runnable {
        accumulatedSeekSec = 0L
        consecutiveSeekTaps = 0
        lastSeekDirection = 0
        seekFeedback.animate().cancel()
        seekFeedback.animate()
            .alpha(0f)
            .setDuration(180L)
            .withEndAction { seekFeedback.visibility = View.GONE }
            .start()
    }

    private val hideSeekPreviewRunnable = Runnable {
        seekPreviewOverlay.animate().cancel()
        seekPreviewOverlay.animate()
            .alpha(0f)
            .setDuration(200L)
            .withEndAction {
                seekPreviewOverlay.visibility = View.GONE
                if (!isHudVisible) {
                    updateSubtitleLift(lifted = false)
                }
            }
            .start()
    }

    private val hideZapBannerRunnable = Runnable {
        hideZapBanner()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        enableImmersiveFullscreen()

        repository = CatalogRepository.getInstance(applicationContext)
        activeProfileId = repository.activeProfileId.value

        bindViews()
        setupSubtitleStyle()
        setupHudControlListeners()
        readLaunchExtras(intent)
        populateMetadata()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })

        btnRetry.setOnClickListener {
            errorOverlay.visibility = View.GONE
            errorCodeBadge.visibility = View.GONE
            errorHint.visibility = View.GONE
            retriedAsHls = false
            liveRetryAttempt = 0
            val resumeSec = if (!isLive && lastKnownPositionSec > 0L) lastKnownPositionSec else null
            resolveAndPlayCurrent(resumeOverrideSec = resumeSec, bypassPrefetch = true)
        }
        btnNextChannelError.setOnClickListener {
            if (isLive) {
                errorOverlay.visibility = View.GONE
                errorCodeBadge.visibility = View.GONE
                errorHint.visibility = View.GONE
                queueChannelZap(+1)
            }
        }
        btnClose.setOnClickListener {
            exitPlayer()
        }
        btnUpNextPlay.setOnClickListener {
            nextEpisode?.let { playNextEpisode(it) }
        }
        btnUpNextDismiss.setOnClickListener {
            upNextDismissed = true
            hideUpNextOverlay()
        }

        if (currentExternalId.isBlank() && currentCmd.isNullOrBlank()) {
            showPlaybackError(
                message = "This title isn't available right now.",
                errorCode = "STK-NO-LINK"
            )
            return
        }

        refreshFavoriteState()
        resolveAndPlayCurrent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (hasPlaybackStarted) {
            captureCurrentPosition()
            saveProgressAsync()
        }
        isExiting = false
        wasStoppedInBackground = false
        activeProfileId = repository.activeProfileId.value
        dismissTrackPicker(restoreFocus = false)
        dismissChannelListDrawer(restoreFocus = false)
        hideUpNextOverlay()
        hideZapBanner(immediate = true)
        hideReconnectPill()
        readLaunchExtras(intent)
        populateMetadata()
        if (currentExternalId.isBlank() && currentCmd.isNullOrBlank()) {
            releasePlayer(clearFeedback = true)
            showPlaybackError(
                message = "This title isn't available right now.",
                errorCode = "STK-NO-LINK"
            )
            return
        }
        refreshFavoriteState()
        resolveAndPlayCurrent()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    override fun onStart() {
        super.onStart()
        if (wasStoppedInBackground && !isFinishing && !isExiting) {
            wasStoppedInBackground = false
            if (errorOverlay.visibility != View.VISIBLE &&
                (currentExternalId.isNotBlank() || !currentCmd.isNullOrBlank())
            ) {
                liveRetryAttempt = 0
                val resumeSec = if (!isLive && lastKnownPositionSec > 0L) lastKnownPositionSec else null
                resolveAndPlayCurrent(resumeOverrideSec = resumeSec, bypassPrefetch = true)
            }
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        bufferingIndicator = findViewById(R.id.bufferingIndicator)
        seekPreviewOverlay = findViewById(R.id.seekPreviewOverlay)
        seekPreviewProgress = findViewById(R.id.seekPreviewProgress)
        seekPreviewPosition = findViewById(R.id.seekPreviewPosition)
        seekPreviewDuration = findViewById(R.id.seekPreviewDuration)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        loadingTitle = findViewById(R.id.loadingTitle)
        seekFeedback = findViewById(R.id.seekFeedback)
        reconnectPill = findViewById(R.id.reconnectPill)
        reconnectStatusText = findViewById(R.id.reconnectStatusText)
        zapBanner = findViewById(R.id.zapBanner)
        zapChannelNumber = findViewById(R.id.zapChannelNumber)
        zapChannelName = findViewById(R.id.zapChannelName)
        zapNowPlaying = findViewById(R.id.zapNowPlaying)
        hudOverlay = findViewById(R.id.hudOverlay)
        badgeLive = findViewById(R.id.badgeLive)
        badgeTimePill = findViewById(R.id.badgeTimePill)
        playerTitle = findViewById(R.id.playerTitle)
        playerSubtitle = findViewById(R.id.playerSubtitle)
        playerStateBadge = findViewById(R.id.playerStateBadge)
        playerSeekBarContainer = findViewById(R.id.playerSeekBarContainer)
        playerProgressBar = findViewById(R.id.playerProgressBar)
        playerPosition = findViewById(R.id.playerPosition)
        playerDuration = findViewById(R.id.playerDuration)
        focusedLabelContainer = findViewById(R.id.focusedLabelContainer)
        focusedControlLabel = findViewById(R.id.focusedControlLabel)
        hudControlsRow = findViewById(R.id.hudControlsRow)
        btnChannelList = findViewById(R.id.btnChannelList)
        btnLastChannel = findViewById(R.id.btnLastChannel)
        btnPrevChannel = findViewById(R.id.btnPrevChannel)
        btnRewind = findViewById(R.id.btnRewind)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNextChannel = findViewById(R.id.btnNextChannel)
        btnForward = findViewById(R.id.btnForward)
        btnAudio = findViewById(R.id.btnAudio)
        btnSubtitles = findViewById(R.id.btnSubtitles)
        btnAspect = findViewById(R.id.btnAspect)
        btnFavorite = findViewById(R.id.btnFavorite)
        trackPickerOverlay = findViewById(R.id.trackPickerOverlay)
        trackPickerTitle = findViewById(R.id.trackPickerTitle)
        trackPickerCount = findViewById(R.id.trackPickerCount)
        trackPickerScroll = findViewById(R.id.trackPickerScroll)
        trackPickerList = findViewById(R.id.trackPickerList)
        trackPickerEmptyHint = findViewById(R.id.trackPickerEmptyHint)
        channelListOverlay = findViewById(R.id.channelListOverlay)
        channelListTitle = findViewById(R.id.channelListTitle)
        channelListCount = findViewById(R.id.channelListCount)
        channelListScroll = findViewById(R.id.channelListScroll)
        channelListItems = findViewById(R.id.channelListItems)
        channelListEmpty = findViewById(R.id.channelListEmpty)
        upNextOverlay = findViewById(R.id.upNextOverlay)
        upNextBadge = findViewById(R.id.upNextBadge)
        upNextCountdown = findViewById(R.id.upNextCountdown)
        upNextTitle = findViewById(R.id.upNextTitle)
        btnUpNextPlay = findViewById(R.id.btnUpNextPlay)
        btnUpNextDismiss = findViewById(R.id.btnUpNextDismiss)
        errorOverlay = findViewById(R.id.playerErrorOverlay)
        errorCodeBadge = findViewById(R.id.playerErrorCodeBadge)
        errorMessage = findViewById(R.id.playerErrorMessage)
        errorHint = findViewById(R.id.playerErrorHint)
        btnRetry = findViewById(R.id.btnPlayerRetry)
        btnNextChannelError = findViewById(R.id.btnPlayerNextChannel)
        btnClose = findViewById(R.id.btnPlayerClose)
    }

    private fun setupSubtitleStyle() {
        playerView.subtitleView?.apply {
            setApplyEmbeddedStyles(true)
            setBottomPaddingFraction(0.08f)
        }
        playerView.resizeMode = aspectModes[aspectModeIndex]
    }

    private fun updateSubtitleLift(lifted: Boolean) {
        playerView.subtitleView?.setBottomPaddingFraction(if (lifted) 0.27f else 0.08f)
    }

    private fun allHudButtons(): List<ImageButton> = listOf(
        btnChannelList,
        btnLastChannel,
        btnPrevChannel,
        btnRewind,
        btnPlayPause,
        btnNextChannel,
        btnForward,
        btnAudio,
        btnSubtitles,
        btnAspect,
        btnFavorite
    )

    private fun setupHudControlListeners() {
        val focusListener = View.OnFocusChangeListener { view, hasFocus ->
            val targetScale = if (hasFocus) 1.12f else 1.0f
            view.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(120L)
                .start()

            if (view === btnFavorite) {
                updateFavoriteButtonVisual()
            }

            if (hasFocus) {
                showFocusedMicroLabel(view)
                resetHudAutoHide()
            } else {
                mainHandler.post {
                    if (allHudButtons().none { it.hasFocus() } && !playerSeekBarContainer.hasFocus()) {
                        hideFocusedMicroLabel()
                    }
                }
            }
        }

        allHudButtons().forEach { button ->
            button.onFocusChangeListener = focusListener
        }

        playerSeekBarContainer.onFocusChangeListener = View.OnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                showFocusedMicroLabel(view)
                resetHudAutoHide()
            } else {
                mainHandler.post {
                    if (allHudButtons().none { it.hasFocus() } && !playerSeekBarContainer.hasFocus()) {
                        hideFocusedMicroLabel()
                    }
                }
            }
        }

        btnChannelList.setOnClickListener {
            openChannelListDrawer(returnFocus = btnChannelList)
        }
        btnLastChannel.setOnClickListener {
            jumpToLastChannel()
        }
        btnPrevChannel.setOnClickListener {
            hideHud(immediate = true)
            queueChannelZap(-1)
        }
        btnNextChannel.setOnClickListener {
            hideHud(immediate = true)
            queueChannelZap(+1)
        }
        btnRewind.setOnClickListener {
            seekByAccelerated(-1, showScrubberPreview = false)
            resetHudAutoHide()
        }
        btnForward.setOnClickListener {
            seekByAccelerated(+1, showScrubberPreview = false)
            resetHudAutoHide()
        }
        btnPlayPause.setOnClickListener {
            togglePlayPause(showToast = false)
        }
        btnAudio.setOnClickListener {
            openAudioPicker()
        }
        btnSubtitles.setOnClickListener {
            openSubtitlesPicker()
        }
        btnAspect.setOnClickListener {
            cycleAspectRatio()
            resetHudAutoHide()
        }
        btnFavorite.setOnClickListener {
            toggleCurrentFavorite()
            resetHudAutoHide()
        }
    }

    private fun configureHudControlsForMode() {
        val prevChannelId = if (isLive) {
            repository.getPreviousPlayedChannelId()?.takeIf { it.isNotBlank() && it != currentExternalId }
        } else {
            null
        }
        btnChannelList.visibility = if (isLive) View.VISIBLE else View.GONE
        btnLastChannel.visibility = if (isLive && prevChannelId != null) View.VISIBLE else View.GONE
        btnPrevChannel.visibility = if (isLive) View.VISIBLE else View.GONE
        btnNextChannel.visibility = if (isLive) View.VISIBLE else View.GONE
        btnRewind.visibility = if (isLive) View.GONE else View.VISIBLE
        btnForward.visibility = if (isLive) View.GONE else View.VISIBLE
        btnFavorite.visibility = if (favoriteTarget() != null) View.VISIBLE else View.GONE

        playerSeekBarContainer.isFocusable = !isLive
        playerSeekBarContainer.isFocusableInTouchMode = !isLive
        playerSeekBarContainer.nextFocusDownId = btnPlayPause.id
        playerSeekBarContainer.nextFocusUpId = playerSeekBarContainer.id
        playerSeekBarContainer.nextFocusLeftId = playerSeekBarContainer.id
        playerSeekBarContainer.nextFocusRightId = playerSeekBarContainer.id

        val visibleButtons = allHudButtons().filter { it.visibility == View.VISIBLE }
        for (i in visibleButtons.indices) {
            val btn = visibleButtons[i]
            btn.nextFocusUpId = if (!isLive) playerSeekBarContainer.id else btn.id
            btn.nextFocusDownId = btn.id
            btn.nextFocusLeftId = if (i > 0) visibleButtons[i - 1].id else btn.id
            btn.nextFocusRightId = if (i < visibleButtons.lastIndex) visibleButtons[i + 1].id else btn.id
        }
    }

    private fun labelForHudButton(view: View): String = when (view.id) {
        R.id.playerSeekBarContainer -> getString(R.string.player_action_seekbar)
        R.id.btnChannelList -> getString(R.string.player_action_channels)
        R.id.btnLastChannel -> getString(R.string.player_action_last_channel)
        R.id.btnPrevChannel -> getString(R.string.player_action_prev_channel)
        R.id.btnNextChannel -> getString(R.string.player_action_next_channel)
        R.id.btnRewind -> getString(R.string.player_action_rw10)
        R.id.btnForward -> getString(R.string.player_action_ff10)
        R.id.btnPlayPause -> if (exoPlayer?.isPlaying == true) {
            getString(R.string.player_action_pause)
        } else {
            getString(R.string.player_action_play)
        }
        R.id.btnAudio -> getString(R.string.player_action_audio)
        R.id.btnSubtitles -> getString(R.string.player_action_subtitles)
        R.id.btnAspect -> currentAspectLabel()
        R.id.btnFavorite -> if (isCurrentFavorite) {
            getString(R.string.player_action_fav_remove)
        } else {
            getString(R.string.player_action_fav_add)
        }
        else -> ""
    }

    private fun showFocusedMicroLabel(anchor: View) {
        val labelText = labelForHudButton(anchor)
        if (labelText.isBlank()) {
            hideFocusedMicroLabel()
            return
        }
        focusedControlLabel.text = labelText
        focusedControlLabel.visibility = View.VISIBLE
        focusedControlLabel.animate().cancel()
        focusedControlLabel.animate()
            .alpha(1f)
            .setDuration(120L)
            .start()
        focusedControlLabel.post { positionMicroLabelOver(anchor) }
    }

    private fun positionMicroLabelOver(anchor: View) {
        val containerWidth = focusedLabelContainer.width
        if (containerWidth <= 0 || anchor.width <= 0) return

        focusedControlLabel.measure(
            View.MeasureSpec.makeMeasureSpec(containerWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(
                focusedLabelContainer.height.coerceAtLeast(1),
                View.MeasureSpec.AT_MOST
            )
        )
        val labelWidth = focusedControlLabel.measuredWidth
        if (labelWidth <= 0) return

        val anchorLoc = IntArray(2)
        val containerLoc = IntArray(2)
        anchor.getLocationInWindow(anchorLoc)
        focusedLabelContainer.getLocationInWindow(containerLoc)

        val anchorCenterX = (anchorLoc[0] - containerLoc[0]) + (anchor.width / 2f)
        val containerCenterX = containerWidth / 2f
        val maxOffset = ((containerWidth - labelWidth) / 2f).coerceAtLeast(0f)
        val desiredOffset = (anchorCenterX - containerCenterX).coerceIn(-maxOffset, maxOffset)
        focusedControlLabel.translationX = desiredOffset
    }

    private fun hideFocusedMicroLabel() {
        focusedControlLabel.animate().cancel()
        focusedControlLabel.animate()
            .alpha(0f)
            .setDuration(100L)
            .withEndAction { focusedControlLabel.visibility = View.INVISIBLE }
            .start()
    }

    private fun refreshFocusedMicroLabelIfNeeded() {
        val focused = allHudButtons().firstOrNull { it.hasFocus() } ?: return
        showFocusedMicroLabel(focused)
    }

    private fun readLaunchExtras(sourceIntent: Intent) {
        currentItemType = sourceIntent.getStringExtra(EXTRA_ITEM_TYPE)
            ?.trim()
            ?.lowercase(Locale.US)
            ?.ifBlank { "live" }
            ?: "live"
        currentExternalId = sourceIntent.getStringExtra(EXTRA_EXTERNAL_ID).orEmpty().trim()
        currentCmd = sourceIntent.getStringExtra(EXTRA_CMD)?.trim()?.takeIf { it.isNotEmpty() }
        currentCategoryId = sourceIntent.getStringExtra(EXTRA_CATEGORY_EXTERNAL_ID)
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "*" }
        currentEpisodeNum = if (sourceIntent.hasExtra(EXTRA_EPISODE_NUM)) {
            sourceIntent.getIntExtra(EXTRA_EPISODE_NUM, -1).takeIf { it >= 0 }
        } else {
            null
        }
        currentTitle = sourceIntent.getStringExtra(EXTRA_TITLE).orEmpty().trim()
        currentPoster = sourceIntent.getStringExtra(EXTRA_POSTER).orEmpty().trim()
        currentSubtitle = ""
        currentSeriesExternalId = ""
        currentSeasonNum = null
        currentChannelNumber = null
        currentLiveProgram = null
        isCurrentFavorite = false
        nextEpisode = null
        upNextDismissed = false
        pendingZapSteps.clear()
        pendingZapChannel = null
        retriedAsHls = false
        liveRetryAttempt = 0
        hasPlaybackStarted = false
        liveHistoryRecorded = false
        lastKnownPositionSec = 0L
        lastKnownDurationSec = 0L
        lastSeekEventMs = 0L
        consecutiveSeekTaps = 0
        lastSeekDirection = 0
    }

    private fun populateMetadata() {
        val (displayTitle, displaySubtitle) = formatDisplayTitleAndSubtitle()
        playerTitle.text = displayTitle
        loadingTitle.text = displayTitle

        if (displaySubtitle.isNotBlank()) {
            playerSubtitle.text = displaySubtitle
            playerSubtitle.visibility = View.VISIBLE
        } else {
            playerSubtitle.visibility = View.GONE
        }

        badgeLive.visibility = if (isLive) View.VISIBLE else View.GONE
        badgeTimePill.visibility = View.GONE

        configureHudControlsForMode()
        updateFavoriteButtonVisual()
        updatePlayPauseButtonVisual()
        if (isLive) {
            updateLiveTimelineDisplay()
        }
    }

    private fun formatDisplayTitleAndSubtitle(): Pair<String, String> {
        val rawTitle = currentTitle.ifBlank { getString(R.string.player_now_playing) }
        val chNum = currentChannelNumber
        if (isLive) {
            val title = if (chNum != null && chNum > 0 && !rawTitle.startsWith("#$chNum ")) {
                "#$chNum $rawTitle"
            } else {
                rawTitle
            }
            return title to currentSubtitle
        }

        if (currentItemType.equals("episode", ignoreCase = true) &&
            currentSeasonNum != null &&
            currentEpisodeNum != null
        ) {
            val epTag = "S${currentSeasonNum}E${currentEpisodeNum}"
            val cleanTitle = rawTitle.removeSuffix(" • $epTag").trim().ifBlank { rawTitle }
            val cleanSub = when {
                currentSubtitle.isBlank() -> epTag
                currentSubtitle.contains(epTag, ignoreCase = true) -> currentSubtitle
                else -> "$epTag • $currentSubtitle"
            }
            return cleanTitle to cleanSub
        }

        return rawTitle to currentSubtitle
    }

    private fun showLoadingOverlay() {
        loadingTitle.text = formatDisplayTitleAndSubtitle().first
        loadingOverlay.visibility = View.VISIBLE
        bufferingIndicator.visibility = View.GONE
        errorOverlay.visibility = View.GONE
        hideHud(immediate = true)
        dismissTrackPicker(restoreFocus = false)
        dismissChannelListDrawer(restoreFocus = false)
        hideUpNextOverlay()
    }

    private fun stopAndReleasePlayerForSwitch(clearFeedback: Boolean = false) {
        stopWatchdogLoop()
        progressSyncJob?.cancel()
        stopHudTickLoop()
        mainHandler.removeCallbacks(hideHudRunnable)
        if (clearFeedback) {
            mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
            mainHandler.removeCallbacks(hideSeekPreviewRunnable)
            seekFeedback.visibility = View.GONE
            seekPreviewOverlay.visibility = View.GONE
            updateSubtitleLift(lifted = false)
        }
        exoPlayer?.let { player ->
            runCatching { player.stop() }
            runCatching { player.clearMediaItems() }
            playerView.player = null
            runCatching { player.release() }
        }
        exoPlayer = null
    }

    private fun resolveAndPlayCurrent(
        resumeOverrideSec: Long? = null,
        keepZapBanner: Boolean = false,
        isLiveReconnect: Boolean = false,
        bypassPrefetch: Boolean = false,
        isVodRecovery: Boolean = false
    ) {
        if (!isVodRecovery) vodLinkRecoveryAttempted = false
        pausedAtMs = null
        if (!keepZapBanner) {
            cancelPendingZaps()
        }
        liveRetryJob?.cancel()
        resolveJob?.cancel()

        // 1-Connection-Safe: terminate active player & media item BEFORE calling create_link
        stopAndReleasePlayerForSwitch()

        val generation = ++playbackGeneration
        val itemType = currentItemType
        val externalId = currentExternalId
        val cmd = currentCmd
        val episodeNum = currentEpisodeNum

        hasPlaybackStarted = false
        liveHistoryRecorded = false
        retriedAsHls = false
        if (!isLiveReconnect) {
            liveRetryAttempt = 0
            consecutiveLiveLagCount = 0
            hideReconnectPill()
        }

        if (keepZapBanner || isLiveReconnect) {
            loadingOverlay.visibility = View.GONE
            errorOverlay.visibility = View.GONE
            bufferingIndicator.visibility = View.VISIBLE
        } else {
            showLoadingOverlay()
        }

        resolveJob = lifecycleScope.launch {
            try {
                if (itemType == "live" && externalId.isNotBlank()) {
                    val ch = withContext(Dispatchers.IO) {
                        repository.getChannelById(externalId, activeProfileId)
                    }
                    if (generation == playbackGeneration && ch != null) {
                        currentChannelNumber = ch.number.takeIf { it > 0 }
                        if (currentTitle.isBlank()) currentTitle = ch.name
                        currentLiveProgram = ch.nowPlaying
                        isCurrentFavorite = ch.isFavorite
                        if (currentSubtitle.isBlank()) {
                            currentSubtitle = ch.nowPlaying?.title?.ifBlank { ch.categoryTitle }
                                ?: ch.categoryTitle
                        }
                        populateMetadata()
                        if (keepZapBanner) {
                            showZapBanner(ch, autoHide = false)
                        }
                    }
                }

                val resolved = withContext(Dispatchers.IO) {
                    repository.resolvePlayback(
                        itemType = itemType,
                        externalId = externalId,
                        cmdOverride = cmd,
                        episodeNum = episodeNum,
                        bypassPrefetch = bypassPrefetch
                    )
                }

                if (generation != playbackGeneration) return@launch

                applyResolvedMetadata(resolved)
                val targetResumeSec = if (isLive) {
                    0L
                } else {
                    (resumeOverrideSec ?: resolved.resumePositionSec).coerceAtLeast(0L)
                }
                lastKnownPositionSec = targetResumeSec
                loadingOverlay.visibility = View.GONE
                startPlayback(
                    resolved = resolved,
                    forceHls = false,
                    resumeSec = targetResumeSec,
                    generation = generation,
                    showHudOnStart = !keepZapBanner && !isLiveReconnect
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (generation != playbackGeneration) return@launch
                val diagCode = DiagnosticsLog.mapStalkerCode(e.code, e.message)
                val rawDetail = "${e.code.orEmpty()} ${e.message.orEmpty()} ${e.blockMsg.orEmpty()}".trim()
                DiagnosticsLog.record(diagCode, "stalker", rawDetail)
                if (isLive && isLiveReconnect && liveRetryAttempt < LIVE_RETRY_DELAYS_MS.size) {
                    scheduleLiveReconnect(
                        generation = generation,
                        fallbackErrorCode = diagCode,
                        fallbackMessage = DiagnosticsLog.redact(formatStalkerError(e))
                    )
                } else {
                    hideReconnectPill()
                    hideZapBanner(immediate = true)
                    showPlaybackError(
                        message = DiagnosticsLog.redact(formatStalkerError(e)),
                        errorCode = diagCode
                    )
                }
            } catch (e: Exception) {
                if (generation != playbackGeneration) return@launch
                val detail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                val diagCode = DiagnosticsLog.mapStalkerCode(null, detail)
                DiagnosticsLog.record(diagCode, "player", detail)
                if (isLive && isLiveReconnect && liveRetryAttempt < LIVE_RETRY_DELAYS_MS.size) {
                    scheduleLiveReconnect(
                        generation = generation,
                        fallbackErrorCode = diagCode,
                        fallbackMessage = DiagnosticsLog.redact(detail)
                    )
                } else {
                    hideReconnectPill()
                    hideZapBanner(immediate = true)
                    showPlaybackError(
                        message = DiagnosticsLog.redact(detail),
                        errorCode = diagCode
                    )
                }
            }
        }
    }

    private fun applyResolvedMetadata(resolved: ResolvedStream) {
        currentItemType = resolved.itemType.ifBlank { currentItemType }
        currentExternalId = resolved.externalId.ifBlank { currentExternalId }
        currentSeriesExternalId = resolved.seriesExternalId
        currentSeasonNum = resolved.seasonNum
        currentEpisodeNum = resolved.episodeNum ?: currentEpisodeNum
        if (resolved.title.isNotBlank()) {
            currentTitle = resolved.title
        }
        if (resolved.subtitle.isNotBlank() || currentSubtitle.isBlank()) {
            currentSubtitle = resolved.subtitle
        }
        if (resolved.poster.isNotBlank()) {
            currentPoster = resolved.poster
        }
        populateMetadata()
        if (!isLive) {
            refreshFavoriteState()
            if (currentItemType.equals("episode", ignoreCase = true) && currentSeriesExternalId.isNotBlank()) {
                lookupNextEpisode()
            }
        }
    }

    private fun startPlayback(
        resolved: ResolvedStream,
        forceHls: Boolean,
        resumeSec: Long,
        generation: Long,
        showHudOnStart: Boolean = true
    ) {
        if (generation != playbackGeneration) return
        stopAndReleasePlayerForSwitch()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bufferingIndicator.visibility = View.VISIBLE
        loadingOverlay.visibility = View.GONE
        errorOverlay.visibility = View.GONE

        val userAgent = resolved.headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?: StalkerClient.DEFAULT_MAG_USER_AGENT

        val safeHeaders = LinkedHashMap<String, String>()
        val originScopedHeaders = LinkedHashMap<String, String>()
        for ((k, v) in resolved.headers) {
            if (k.equals("User-Agent", ignoreCase = true) || k.isBlank() || v.isBlank()) continue
            if (k.equals("Cookie", ignoreCase = true) ||
                k.equals("Authorization", ignoreCase = true) ||
                k.equals("Referer", ignoreCase = true)
            ) {
                originScopedHeaders[k] = v
            } else {
                safeHeaders[k] = v
            }
        }

        // Attach portal credentials per-request ONLY when the actual hop matches the stream's exact origin
        // (scheme + host + port), preventing leaks to third-party HLS segment/key CDNs or redirect hops.
        val scopedCallFactory = if (originScopedHeaders.isEmpty()) {
            playbackOkHttpClient
        } else {
            val streamOriginUrl = resolved.streamUrl
            playbackOkHttpClient.newBuilder()
                .addNetworkInterceptor { chain ->
                    val req = chain.request()
                    if (com.stalkerott.firetv.data.StalkerParsers.isSameOrigin(streamOriginUrl, req.url.toString())) {
                        val rb = req.newBuilder()
                        for ((hk, hv) in originScopedHeaders) {
                            rb.header(hk, hv)
                        }
                        chain.proceed(rb.build())
                    } else {
                        chain.proceed(req)
                    }
                }
                .build()
        }

        val okHttpDataSourceFactory = OkHttpDataSource.Factory(scopedCallFactory)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(safeHeaders)

        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)

        // Fire TV 4K RAM-safe buffer ceilings: 20 MB for Live TV, 36 MB for VOD scrubbing headroom
        val loadControl = if (isLive) {
            DefaultLoadControl.Builder()
                .setTargetBufferBytes(LIVE_TARGET_BUFFER_BYTES)
                .setBufferDurationsMs(
                    8_000,
                    20_000,
                    1_000,
                    1_500
                )
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setTargetBufferBytes(VOD_TARGET_BUFFER_BYTES)
                .setBufferDurationsMs(
                    15_000,
                    45_000,
                    750,
                    1_500
                )
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (generation != playbackGeneration) return
                if (!playWhenReady && pausedAtMs == null) {
                    pausedAtMs = android.os.SystemClock.elapsedRealtime()
                } else if (playWhenReady) {
                    pausedAtMs = null
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (generation != playbackGeneration) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        bufferingIndicator.visibility = View.VISIBLE
                        updatePlayStateBadge()
                    }
                    Player.STATE_READY -> {
                        bufferingIndicator.visibility = View.GONE
                        liveRetryAttempt = 0
                        consecutiveLiveLagCount = 0
                        hideReconnectPill()
                        hasPlaybackStarted = true
                        if (isLive && currentExternalId.isNotBlank()) {
                            repository.recordPlayedChannel(currentExternalId)
                            configureHudControlsForMode()
                        }
                        updatePlayStateBadge()
                        updatePlayPauseButtonVisual()
                        if (isHudVisible) {
                            updateHudMetrics()
                        }
                        if (zapBanner.visibility == View.VISIBLE) {
                            scheduleZapBannerAutoHide()
                        }
                        if (player.isPlaying) {
                            startWatchdogLoop()
                        }
                        if (isLive && !liveHistoryRecorded) {
                            liveHistoryRecorded = true
                            saveProgressAsync(completedOverride = false)
                        }
                    }
                    Player.STATE_ENDED -> {
                        bufferingIndicator.visibility = View.GONE
                        stopWatchdogLoop()
                        if (isLive) {
                            val diagCode = "EXO-NET-IO"
                            val msg = "Live stream ended unexpectedly."
                            DiagnosticsLog.record(diagCode, "player", msg)
                            if (liveRetryAttempt < LIVE_RETRY_DELAYS_MS.size) {
                                scheduleLiveReconnect(
                                    generation = generation,
                                    fallbackErrorCode = diagCode,
                                    fallbackMessage = msg
                                )
                            } else {
                                hideReconnectPill()
                                showPlaybackError(
                                    message = "Playback ended unexpectedly.",
                                    errorCode = diagCode
                                )
                            }
                        } else {
                            hasPlaybackStarted = true
                            captureCurrentPosition(markEnded = true)
                            val autoPlayNext = nextEpisode?.takeIf { !upNextDismissed }
                            if (autoPlayNext != null) {
                                saveProgressAsync(completedOverride = true)
                                playNextEpisode(autoPlayNext)
                            } else {
                                exitPlayer(completedOverride = true)
                            }
                        }
                    }
                    Player.STATE_IDLE -> {
                        bufferingIndicator.visibility = View.GONE
                        stopWatchdogLoop()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (generation != playbackGeneration) return
                updatePlayStateBadge()
                updatePlayPauseButtonVisual()
                refreshFocusedMicroLabelIfNeeded()
                if (isPlaying) {
                    startWatchdogLoop()
                    resetHudAutoHide()
                } else {
                    stopWatchdogLoop()
                    if (player.playbackState == Player.STATE_READY) {
                        captureCurrentPosition()
                        saveProgressAsync()
                        if (!isTrackPickerVisible && errorOverlay.visibility != View.VISIBLE) {
                            showHud(autoHide = false, focusTarget = btnPlayPause)
                        }
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (generation != playbackGeneration) return
                refreshFocusedMicroLabelIfNeeded()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (generation != playbackGeneration) return
                stopWatchdogLoop()

                val httpError = generateSequence(error as Throwable) { it.cause }
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()
                if (!isLive && !vodLinkRecoveryAttempted && httpError != null &&
                    PlaybackResumePolicy.isExpiredLinkStatus(httpError.responseCode)
                ) {
                    vodLinkRecoveryAttempted = true
                    captureCurrentPosition()
                    resolveAndPlayCurrent(
                        resumeOverrideSec = lastKnownPositionSec,
                        bypassPrefetch = true,
                        isVodRecovery = true
                    )
                    return
                }

                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    DiagnosticsLog.record(
                        code = "EXO-LIVE-LAG",
                        category = "player",
                        rawMessage = error.localizedMessage ?: "Behind live window; re-syncing to live edge"
                    )
                    if (++consecutiveLiveLagCount <= 3) {
                        bufferingIndicator.visibility = View.VISIBLE
                        player.seekToDefaultPosition()
                        player.prepare()
                        return
                    }
                    consecutiveLiveLagCount = 0
                }

                val isUnrecognizedFormat =
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                        error.cause is UnrecognizedInputFormatException
                if (!retriedAsHls && !forceHls && isUnrecognizedFormat) {
                    retriedAsHls = true
                    captureCurrentPosition()
                    startPlayback(
                        resolved = resolved,
                        forceHls = true,
                        resumeSec = if (isLive) 0L else lastKnownPositionSec,
                        generation = generation,
                        showHudOnStart = false
                    )
                    return
                }

                val diagCode = DiagnosticsLog.mapExoErrorCode(error.errorCodeName)
                val rawDetail = error.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Playback error (${error.errorCodeName})"
                DiagnosticsLog.record(diagCode, "player", "${error.errorCodeName}: $rawDetail")
                val redactedDetail = DiagnosticsLog.redact(rawDetail)

                if (isLive &&
                    isLiveRecoverableError(error) &&
                    liveRetryAttempt < LIVE_RETRY_DELAYS_MS.size
                ) {
                    scheduleLiveReconnect(
                        generation = generation,
                        fallbackErrorCode = diagCode,
                        fallbackMessage = redactedDetail
                    )
                    return
                }

                bufferingIndicator.visibility = View.GONE
                hideReconnectPill()
                hideZapBanner(immediate = true)
                showPlaybackError(message = redactedDetail, errorCode = diagCode)
            }
        })

        val streamUrl = resolved.streamUrl
        val mediaItemBuilder = MediaItem.Builder().setUri(streamUrl)
        val mimeType = when {
            forceHls -> MimeTypes.APPLICATION_M3U8
            streamUrl.contains(".m3u8", ignoreCase = true) ||
                streamUrl.contains("type=m3u8", ignoreCase = true) ||
                streamUrl.contains("output=m3u8", ignoreCase = true) -> MimeTypes.APPLICATION_M3U8
            streamUrl.contains(".mpd", ignoreCase = true) -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        if (mimeType != null) {
            mediaItemBuilder.setMimeType(mimeType)
        }

        playerView.resizeMode = aspectModes[aspectModeIndex]
        playerView.player = player
        exoPlayer = player

        val mediaItem = mediaItemBuilder.build()
        if (!isLive && resumeSec > 0L) {
            player.setMediaItem(mediaItem, resumeSec * 1000L)
        } else {
            player.setMediaItem(mediaItem)
        }
        player.playWhenReady = true
        player.prepare()

        if (showHudOnStart) {
            showHud(autoHide = true, focusTarget = btnPlayPause)
        }
        startPeriodicLoops()
    }

    private fun isLiveRecoverableError(error: PlaybackException): Boolean {
        return error.errorCode in 1000..3999
    }

    private fun scheduleLiveReconnect(
        generation: Long,
        fallbackErrorCode: String,
        fallbackMessage: String
    ) {
        if (generation != playbackGeneration) return
        if (liveRetryAttempt >= LIVE_RETRY_DELAYS_MS.size) {
            hideReconnectPill()
            showPlaybackError(message = fallbackMessage, errorCode = fallbackErrorCode)
            return
        }

        val attemptNumber = ++liveRetryAttempt
        val delayMs = LIVE_RETRY_DELAYS_MS[attemptNumber - 1]

        // 1-Connection-Safe: release stalled stream socket before waiting and issuing fresh create_link
        stopAndReleasePlayerForSwitch()
        hideHud(immediate = true)
        dismissTrackPicker(restoreFocus = false)
        bufferingIndicator.visibility = View.VISIBLE
        showReconnectPill(attemptNumber, LIVE_RETRY_DELAYS_MS.size)

        liveRetryJob?.cancel()
        liveRetryJob = lifecycleScope.launch {
            delay(delayMs)
            if (generation != playbackGeneration || isExiting) return@launch
            resolveAndPlayCurrent(isLiveReconnect = true, bypassPrefetch = true)
        }
    }

    private fun showReconnectPill(attempt: Int, maxAttempts: Int) {
        reconnectStatusText.text = getString(R.string.player_reconnecting)
        reconnectPill.visibility = View.VISIBLE
    }

    private fun hideReconnectPill() {
        reconnectPill.visibility = View.GONE
    }

    private fun startPeriodicLoops() {
        progressSyncJob?.cancel()
        if (isHudVisible) {
            startHudTickLoop()
        } else {
            stopHudTickLoop()
        }

        progressSyncJob = lifecycleScope.launch {
            var lastSaveElapsedMs = 0L
            while (isActive) {
                val player = exoPlayer
                val checkUpNext = !isLive &&
                    hasPlaybackStarted &&
                    player?.isPlaying == true &&
                    nextEpisode != null &&
                    !upNextDismissed

                val stepDelayMs = if (checkUpNext && isNearEndForUpNext(player)) {
                    updateUpNextCountdown(player)
                    1_000L
                } else {
                    if (isUpNextVisible) hideUpNextOverlay()
                    5_000L
                }

                delay(stepDelayMs)
                lastSaveElapsedMs += stepDelayMs
                if (lastSaveElapsedMs >= PROGRESS_SAVE_INTERVAL_MS) {
                    lastSaveElapsedMs = 0L
                    if (!isLive && hasPlaybackStarted && exoPlayer?.isPlaying == true) {
                        captureCurrentPosition()
                        saveProgressAsync()
                    }
                }
            }
        }
    }

    private fun startHudTickLoop() {
        hudTickJob?.cancel()
        hudTickJob = lifecycleScope.launch {
            while (isActive && isHudVisible) {
                updateHudMetrics()
                delay(1_000L)
            }
        }
    }

    private fun stopHudTickLoop() {
        hudTickJob?.cancel()
        hudTickJob = null
    }

    private fun startWatchdogLoop() {
        if (watchdogJob?.isActive == true || isExiting) return
        watchdogJob = lifecycleScope.launch {
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                if (exoPlayer?.isPlaying == true && !isExiting) {
                    repository.sendWatchdogHeartbeat()
                }
            }
        }
    }

    private fun stopWatchdogLoop() {
        watchdogJob?.cancel()
        watchdogJob = null
    }

    // ---- 350 ms Debounced, 1-Connection-Safe Live TV Channel Zapping ----

    private fun queueChannelZap(delta: Int) {
        if (!isLive || currentExternalId.isBlank()) return
        errorOverlay.visibility = View.GONE
        errorCodeBadge.visibility = View.GONE
        hideReconnectPill()
        if (isHudVisible) {
            hideHud(immediate = true)
        }
        dismissTrackPicker(restoreFocus = false)

        zapCommitJob?.cancel()
        pendingZapSteps.addLast(delta)

        if (zapDrainJob?.isActive == true) return
        zapDrainJob = lifecycleScope.launch {
            while (pendingZapSteps.isNotEmpty() && isActive) {
                val step = pendingZapSteps.removeFirst()
                val fromId = pendingZapChannel?.externalId ?: currentExternalId
                val nextChannel = withContext(Dispatchers.IO) {
                    repository.getAdjacentChannel(
                        currentExternalId = fromId,
                        delta = step,
                        profileId = activeProfileId,
                        categoryExternalId = currentCategoryId
                    )
                }
                if (nextChannel == null || nextChannel.externalId == fromId) {
                    showFeedback(getString(R.string.player_no_adjacent_channel), durationMs = 1_400L)
                    continue
                }
                pendingZapChannel = nextChannel
                showZapBanner(nextChannel, autoHide = false)
            }

            val candidate = pendingZapChannel ?: return@launch
            zapCommitJob?.cancel()
            zapCommitJob = lifecycleScope.launch {
                delay(ZAP_DEBOUNCE_MS)
                val target = pendingZapChannel ?: return@launch
                pendingZapChannel = null
                commitChannelZap(target)
            }
        }
    }

    private fun commitChannelZap(target: ChannelItem) {
        if (target.externalId == currentExternalId &&
            exoPlayer != null &&
            errorOverlay.visibility != View.VISIBLE
        ) {
            scheduleZapBannerAutoHide()
            return
        }

        if (hasPlaybackStarted) {
            saveProgressAsync(completedOverride = false)
        }

        // 1-Connection-Safe: immediately close active connection before resolving next channel
        stopAndReleasePlayerForSwitch()

        currentExternalId = target.externalId
        currentCmd = target.cmd.takeIf { it.isNotBlank() }
        currentTitle = target.name
        currentSubtitle = target.nowPlaying?.title?.ifBlank { target.categoryTitle }
            ?: target.categoryTitle
        currentPoster = target.logo
        currentChannelNumber = target.number.takeIf { it > 0 }
        currentLiveProgram = target.nowPlaying
        isCurrentFavorite = target.isFavorite
        populateMetadata()
        showZapBanner(target, autoHide = false)

        resolveAndPlayCurrent(keepZapBanner = true)
    }

    private fun cancelPendingZaps() {
        pendingZapSteps.clear()
        pendingZapChannel = null
        zapDrainJob?.cancel()
        zapDrainJob = null
        zapCommitJob?.cancel()
        zapCommitJob = null
    }

    private fun showZapBanner(channel: ChannelItem, autoHide: Boolean) {
        mainHandler.removeCallbacks(hideZapBannerRunnable)
        zapChannelNumber.text = if (channel.number > 0) "Ch ${channel.number}" else getString(R.string.player_live)
        zapChannelName.text = stripChannelPrefix(channel.name)
        val epgLine = channel.nowPlaying?.title?.takeIf { it.isNotBlank() }
            ?: channel.categoryTitle.takeIf { it.isNotBlank() }
            .orEmpty()
        if (epgLine.isNotBlank()) {
            zapNowPlaying.text = epgLine
            zapNowPlaying.visibility = View.VISIBLE
        } else {
            zapNowPlaying.visibility = View.GONE
        }

        zapBanner.animate().cancel()
        if (zapBanner.visibility != View.VISIBLE) {
            zapBanner.alpha = 0f
            zapBanner.visibility = View.VISIBLE
        }
        zapBanner.animate().alpha(1f).setDuration(140L).start()

        if (autoHide) {
            scheduleZapBannerAutoHide()
        }
    }

    private fun scheduleZapBannerAutoHide() {
        mainHandler.removeCallbacks(hideZapBannerRunnable)
        mainHandler.postDelayed(hideZapBannerRunnable, ZAP_BANNER_HIDE_MS)
    }

    private fun hideZapBanner(immediate: Boolean = false) {
        mainHandler.removeCallbacks(hideZapBannerRunnable)
        zapBanner.animate().cancel()
        if (immediate) {
            zapBanner.alpha = 0f
            zapBanner.visibility = View.GONE
        } else if (zapBanner.visibility == View.VISIBLE) {
            zapBanner.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction { zapBanner.visibility = View.GONE }
                .start()
        }
    }

    // ---- Audio / Subtitles Track Picker & Aspect Ratio Cycling ----

    private fun openAudioPicker() {
        val player = exoPlayer ?: return
        val options = buildAudioTrackOptions(player)
        pickerReturnFocusView = btnAudio
        showTrackPicker(
            title = getString(R.string.player_picker_audio_title),
            countLabel = if (options.isNotEmpty()) "${options.size}" else "",
            options = options,
            emptyHint = if (options.isEmpty()) getString(R.string.player_no_audio_tracks) else null
        ) { chosen ->
            val group = chosen.group ?: return@showTrackPicker
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, chosen.trackIndex))
                .build()
            showFeedback("${getString(R.string.player_action_audio)}: ${chosen.title}")
            dismissTrackPicker(restoreFocus = true)
        }
    }

    private fun openSubtitlesPicker() {
        val player = exoPlayer ?: return
        val options = buildSubtitleTrackOptions(player)
        val hasSubtitleTracks = options.size > 1
        pickerReturnFocusView = btnSubtitles
        showTrackPicker(
            title = getString(R.string.player_picker_subtitles_title),
            countLabel = if (hasSubtitleTracks) "${options.size - 1}" else "",
            options = options,
            emptyHint = if (!hasSubtitleTracks) getString(R.string.player_no_subtitle_tracks) else null
        ) { chosen ->
            if (chosen.isOffOption) {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                showFeedback("${getString(R.string.player_action_subtitles)}: ${getString(R.string.player_track_off)}")
            } else {
                val group = chosen.group ?: return@showTrackPicker
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, chosen.trackIndex))
                    .build()
                showFeedback("${getString(R.string.player_action_subtitles)}: ${chosen.title}")
            }
            dismissTrackPicker(restoreFocus = true)
        }
    }

    private fun buildAudioTrackOptions(player: ExoPlayer): List<TrackOption> {
        val out = ArrayList<TrackOption>()
        var trackOrdinal = 0
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                trackOrdinal++
                val format = group.getTrackFormat(i)
                val title = formatTrackPrimaryName(format, "Audio $trackOrdinal")
                val detail = buildAudioTechDetail(format)
                out.add(
                    TrackOption(
                        title = title,
                        detail = detail,
                        isSelected = group.isTrackSelected(i),
                        group = group,
                        trackIndex = i
                    )
                )
            }
        }
        return out
    }

    private fun buildSubtitleTrackOptions(player: ExoPlayer): List<TrackOption> {
        val textDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val tracks = ArrayList<TrackOption>()
        var anySelected = false
        var trackOrdinal = 0

        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                trackOrdinal++
                val format = group.getTrackFormat(i)
                val selected = !textDisabled && group.isTrackSelected(i)
                if (selected) anySelected = true
                val title = formatTrackPrimaryName(format, "Subtitle $trackOrdinal")
                val detail = buildSubtitleTechDetail(format)
                tracks.add(
                    TrackOption(
                        title = title,
                        detail = detail,
                        isSelected = selected,
                        group = group,
                        trackIndex = i
                    )
                )
            }
        }

        val out = ArrayList<TrackOption>(tracks.size + 1)
        out.add(
            TrackOption(
                title = getString(R.string.player_track_off),
                detail = "",
                isSelected = textDisabled || !anySelected,
                isOffOption = true
            )
        )
        out.addAll(tracks)
        return out
    }

    private fun formatTrackPrimaryName(format: Format, fallback: String): String {
        val rawLang = format.language?.trim().orEmpty()
        val langDisplay = if (rawLang.isNotBlank() && !rawLang.equals("und", ignoreCase = true)) {
            val locale = Locale.forLanguageTag(rawLang.replace('_', '-'))
            locale.getDisplayLanguage(Locale.getDefault())
                .takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
                ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                ?: rawLang.uppercase(Locale.US)
        } else {
            ""
        }

        val label = format.label?.trim().orEmpty()
        return when {
            langDisplay.isNotBlank() && label.isNotBlank() &&
                !label.equals(langDisplay, ignoreCase = true) &&
                !label.contains(langDisplay, ignoreCase = true) -> "$langDisplay ($label)"
            label.isNotBlank() -> label
            langDisplay.isNotBlank() -> langDisplay
            else -> fallback
        }
    }

    private fun buildAudioTechDetail(format: Format): String {
        return when (format.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> ""
        }
    }

    private fun buildSubtitleTechDetail(format: Format): String = ""

    private fun showTrackPicker(
        title: String,
        countLabel: String,
        options: List<TrackOption>,
        emptyHint: String?,
        onSelected: (TrackOption) -> Unit
    ) {
        mainHandler.removeCallbacks(hideHudRunnable)
        trackPickerTitle.text = title
        trackPickerCount.text = countLabel
        trackPickerCount.visibility = if (countLabel.isNotBlank()) View.VISIBLE else View.GONE
        if (!emptyHint.isNullOrBlank()) {
            trackPickerEmptyHint.text = emptyHint
            trackPickerEmptyHint.visibility = View.VISIBLE
        } else {
            trackPickerEmptyHint.visibility = View.GONE
        }

        trackPickerList.removeAllViews()
        val rowViews = ArrayList<View>(options.size)
        var initialFocusIndex = 0

        val rowHeight = dp(52)
        val rowPadH = dp(16)
        val rowPadV = dp(10)
        val rowGap = dp(8)
        val checkSize = dp(20)

        options.forEachIndexed { index, option ->
            if (option.isSelected) {
                initialFocusIndex = index
            }
            val row = LinearLayout(this).apply {
                id = View.generateViewId()
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = rowHeight
                setPadding(rowPadH, rowPadV, rowPadH, rowPadV)
                setBackgroundResource(R.drawable.player_picker_item_bg)
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                isSelected = option.isSelected
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = rowGap
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val titleTv = TextView(this).apply {
                text = option.title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            textCol.addView(titleTv)

            if (option.detail.isNotBlank()) {
                val detailTv = TextView(this).apply {
                    text = option.detail
                    setTextColor(Color.parseColor("#C5CCD8"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                textCol.addView(detailTv)
            }
            row.addView(textCol)

            val checkIv = ImageView(this).apply {
                setImageResource(R.drawable.player_ic_check)
                visibility = if (option.isSelected) View.VISIBLE else View.INVISIBLE
                layoutParams = LinearLayout.LayoutParams(checkSize, checkSize).apply {
                    marginStart = dp(12)
                }
            }
            row.addView(checkIv)

            row.setOnClickListener {
                onSelected(option)
            }

            trackPickerList.addView(row)
            rowViews.add(row)
        }

        // Trap focus vertically within the picker list
        for (i in rowViews.indices) {
            val row = rowViews[i]
            row.nextFocusLeftId = row.id
            row.nextFocusRightId = row.id
            row.nextFocusUpId = if (i > 0) rowViews[i - 1].id else row.id
            row.nextFocusDownId = if (i < rowViews.lastIndex) rowViews[i + 1].id else row.id
        }

        // Constrain scroll viewport height so tall track lists remain cleanly inside 540dp TV bounds
        val maxScrollHeight = dp(290)
        val estimatedContentHeight = (options.size * (rowHeight + rowGap)).coerceAtLeast(rowHeight)
        val lp = trackPickerScroll.layoutParams
        lp.height = if (estimatedContentHeight > maxScrollHeight) {
            maxScrollHeight
        } else {
            LinearLayout.LayoutParams.WRAP_CONTENT
        }
        trackPickerScroll.layoutParams = lp

        trackPickerOverlay.animate().cancel()
        trackPickerOverlay.alpha = 0f
        trackPickerOverlay.visibility = View.VISIBLE
        trackPickerOverlay.animate().alpha(1f).setDuration(150L).start()

        allHudButtons().forEach { it.clearFocus() }
        val focusTarget = rowViews.getOrNull(initialFocusIndex)
        if (focusTarget != null) {
            focusTarget.post { focusTarget.requestFocus() }
        }
    }

    private fun dismissTrackPicker(restoreFocus: Boolean = true) {
        if (trackPickerOverlay.visibility != View.VISIBLE) return
        trackPickerOverlay.animate().cancel()
        trackPickerOverlay.visibility = View.GONE
        trackPickerList.removeAllViews()
        if (restoreFocus && isHudVisible) {
            val target = pickerReturnFocusView ?: btnPlayPause
            target.post { target.requestFocus() }
            resetHudAutoHide()
        }
        pickerReturnFocusView = null
    }

    private fun cycleAspectRatio() {
        aspectModeIndex = (aspectModeIndex + 1) % aspectModes.size
        playerView.resizeMode = aspectModes[aspectModeIndex]
        val label = currentAspectLabel()
        btnAspect.contentDescription = label
        showFeedback(label)
        refreshFocusedMicroLabelIfNeeded()
    }

    private fun currentAspectLabel(): String = when (aspectModes[aspectModeIndex]) {
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> getString(R.string.player_aspect_fill)
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> getString(R.string.player_aspect_zoom)
        else -> getString(R.string.player_aspect_fit)
    }

    // ---- Favorites ----

    private fun favoriteTarget(): Pair<String, String>? = when {
        isLive && currentExternalId.isNotBlank() -> "live" to currentExternalId
        currentItemType.equals("movie", ignoreCase = true) && currentExternalId.isNotBlank() ->
            "movie" to currentExternalId
        currentItemType.equals("episode", ignoreCase = true) && currentSeriesExternalId.isNotBlank() ->
            "series" to currentSeriesExternalId
        else -> null
    }

    private fun refreshFavoriteState() {
        val target = favoriteTarget() ?: return
        favoriteJob?.cancel()
        favoriteJob = lifecycleScope.launch {
            val fav = withContext(Dispatchers.IO) {
                if (target.first == "live") {
                    repository.getChannelById(target.second, activeProfileId)?.isFavorite == true
                } else {
                    repository.getFavorites(activeProfileId).any {
                        it.itemType == target.first && it.externalId == target.second
                    }
                }
            }
            isCurrentFavorite = fav
            updateFavoriteButtonVisual()
            refreshFocusedMicroLabelIfNeeded()
        }
    }

    private fun toggleCurrentFavorite() {
        val target = favoriteTarget() ?: return
        favoriteJob?.cancel()
        favoriteJob = lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                repository.toggleFavorite(target.first, target.second, activeProfileId)
            }
            isCurrentFavorite = added
            updateFavoriteButtonVisual()
            refreshFocusedMicroLabelIfNeeded()
            showFeedback(
                getString(if (added) R.string.player_fav_added else R.string.player_fav_removed)
            )
        }
    }

    private fun updateFavoriteButtonVisual() {
        btnFavorite.setImageResource(
            if (isCurrentFavorite) R.drawable.player_ic_fav_filled else R.drawable.player_ic_fav
        )
        btnFavorite.contentDescription = getString(
            if (isCurrentFavorite) R.string.player_action_fav_remove else R.string.player_action_fav_add
        )
        val tintColor = if (isCurrentFavorite && !btnFavorite.hasFocus()) {
            Color.parseColor("#FF3B45")
        } else {
            Color.WHITE
        }
        btnFavorite.imageTintList = ColorStateList.valueOf(tintColor)
    }

    // ---- In-Player Live TV Mini Channel Drawer & Last Channel Recall ----

    private fun openChannelListDrawer(returnFocus: View? = null) {
        if (!isLive) return
        mainHandler.removeCallbacks(hideHudRunnable)
        dismissTrackPicker(restoreFocus = false)
        hideZapBanner(immediate = true)
        channelDrawerReturnFocusView = returnFocus

        channelListTitle.text = getString(R.string.player_channel_drawer_title)
        channelListCount.text = ""
        channelListEmpty.visibility = View.GONE
        channelListItems.removeAllViews()

        channelListOverlay.animate().cancel()
        channelListOverlay.alpha = 0f
        channelListOverlay.visibility = View.VISIBLE
        channelListOverlay.animate().alpha(1f).setDuration(140L).start()

        allHudButtons().forEach { it.clearFocus() }
        playerSeekBarContainer.clearFocus()

        channelDrawerJob?.cancel()
        channelDrawerJob = lifecycleScope.launch {
            val page = withContext(Dispatchers.IO) {
                repository.loadChannelsPage(
                    categoryExternalId = currentCategoryId,
                    offset = 0,
                    limit = 80,
                    profileId = activeProfileId
                )
            }
            if (!isChannelListVisible) return@launch

            val channels = page.items
            channelListCount.text = if (page.totalKnown > 0) "${page.totalKnown}" else ""
            channelListItems.removeAllViews()
            if (channels.isEmpty()) {
                channelListEmpty.visibility = View.VISIBLE
                return@launch
            }
            channelListEmpty.visibility = View.GONE

            val rowViews = ArrayList<View>(channels.size)
            var activeIndex = 0
            val rowPadH = dp(14)
            val rowPadV = dp(10)
            val rowGap = dp(6)

            channels.forEachIndexed { index, channel ->
                val isPlaying = channel.externalId == currentExternalId
                if (isPlaying) activeIndex = index

                val row = LinearLayout(this@PlayerActivity).apply {
                    id = View.generateViewId()
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(50)
                    setPadding(rowPadH, rowPadV, rowPadH, rowPadV)
                    setBackgroundResource(R.drawable.player_picker_item_bg)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    isSelected = isPlaying
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (index > 0) topMargin = rowGap
                    }
                }

                if (channel.number > 0) {
                    val numTv = TextView(this@PlayerActivity).apply {
                        text = channel.number.toString()
                        setTextColor(if (isPlaying) Color.parseColor("#FF5C66") else Color.parseColor("#9DA5B4"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTypeface(null, Typeface.BOLD)
                        minWidth = dp(40)
                    }
                    row.addView(numTv)
                }

                val textCol = LinearLayout(this@PlayerActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val nameTv = TextView(this@PlayerActivity).apply {
                    text = stripChannelPrefix(channel.name)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                textCol.addView(nameTv)

                val subText = channel.nowPlaying?.title?.takeIf { it.isNotBlank() }
                    ?: channel.categoryTitle.takeIf { it.isNotBlank() }
                    .orEmpty()
                if (subText.isNotBlank()) {
                    val subTv = TextView(this@PlayerActivity).apply {
                        text = subText
                        setTextColor(Color.parseColor("#AAB2C0"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    textCol.addView(subTv)
                }
                row.addView(textCol)

                if (isPlaying) {
                    val checkIv = ImageView(this@PlayerActivity).apply {
                        setImageResource(R.drawable.player_ic_check)
                        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                            marginStart = dp(10)
                        }
                    }
                    row.addView(checkIv)
                }

                row.setOnClickListener {
                    dismissChannelListDrawer(restoreFocus = false)
                    hideHud(immediate = true)
                    commitChannelZap(channel)
                }

                channelListItems.addView(row)
                rowViews.add(row)
            }

            for (i in rowViews.indices) {
                val r = rowViews[i]
                r.nextFocusLeftId = r.id
                r.nextFocusRightId = r.id
                r.nextFocusUpId = if (i > 0) rowViews[i - 1].id else r.id
                r.nextFocusDownId = if (i < rowViews.lastIndex) rowViews[i + 1].id else r.id
            }

            val focusRow = rowViews.getOrNull(activeIndex)
            if (focusRow != null) {
                focusRow.post {
                    focusRow.requestFocus()
                    channelListScroll.smoothScrollTo(0, (focusRow.top - dp(120)).coerceAtLeast(0))
                }
            }
        }
    }

    private fun dismissChannelListDrawer(restoreFocus: Boolean = true) {
        channelDrawerJob?.cancel()
        channelDrawerJob = null
        if (channelListOverlay.visibility != View.VISIBLE) return
        channelListOverlay.animate().cancel()
        channelListOverlay.visibility = View.GONE
        channelListItems.removeAllViews()
        if (restoreFocus && isHudVisible) {
            val target = channelDrawerReturnFocusView ?: btnChannelList
            target.post { target.requestFocus() }
            resetHudAutoHide()
        }
        channelDrawerReturnFocusView = null
    }

    private fun jumpToLastChannel() {
        if (!isLive) return
        val prevId = repository.getPreviousPlayedChannelId()
            ?.takeIf { it.isNotBlank() && it != currentExternalId }
            ?: return
        hideHud(immediate = true)
        lifecycleScope.launch {
            val prevChannel = withContext(Dispatchers.IO) {
                repository.getChannelById(prevId, activeProfileId)
            }
            if (prevChannel != null) {
                commitChannelZap(prevChannel)
            }
        }
    }

    // ---- Up Next Series Episode Auto-Advance ----

    private fun lookupNextEpisode() {
        val seriesId = currentSeriesExternalId
        if (seriesId.isBlank()) return
        upNextLookupJob?.cancel()
        nextEpisode = null
        upNextDismissed = false
        hideUpNextOverlay()

        upNextLookupJob = lifecycleScope.launch {
            val detail = withContext(Dispatchers.IO) {
                runCatching {
                    repository.getVodDetail(
                        kind = "series",
                        externalId = seriesId,
                        fetchEpisodesIfMissing = false,
                        profileId = activeProfileId
                    )
                }.getOrNull()
            } ?: return@launch

            val sorted = detail.seasons.flatMap { it.episodes }.sortedWith(
                compareBy<EpisodeItem> { it.seasonNum }.thenBy { it.episodeNum }
            )
            val currentIdx = sorted.indexOfFirst { ep ->
                (currentExternalId.isNotBlank() && ep.externalId == currentExternalId) ||
                    (currentSeasonNum != null && currentEpisodeNum != null &&
                        ep.seasonNum == currentSeasonNum && ep.episodeNum == currentEpisodeNum)
            }
            if (currentIdx >= 0 && currentIdx + 1 < sorted.size) {
                nextEpisode = sorted[currentIdx + 1]
            }
        }
    }

    private fun isNearEndForUpNext(player: ExoPlayer?): Boolean {
        val p = player ?: return false
        val durMs = p.duration.takeIf { it != C.TIME_UNSET && it > 45_000L } ?: return false
        val remainingMs = durMs - p.currentPosition.coerceAtLeast(0L)
        return remainingMs in 1_000L..UP_NEXT_WINDOW_MS
    }

    private fun updateUpNextCountdown(player: ExoPlayer?) {
        val next = nextEpisode ?: return
        val p = player ?: return
        if (upNextDismissed || isHudVisible || isTrackPickerVisible) {
            hideUpNextOverlay()
            return
        }
        val durMs = p.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: return
        val remainingSec = ((durMs - p.currentPosition.coerceAtLeast(0L)) / 1000L).coerceAtLeast(1L)
        val epTag = "S${next.seasonNum}E${next.episodeNum}"
        val epTitle = next.title.trim().ifBlank { "Episode ${next.episodeNum}" }
        upNextBadge.text = "${getString(R.string.player_up_next_badge)} • $epTag"
        upNextTitle.text = epTitle
        upNextCountdown.text = getString(R.string.player_up_next_countdown, remainingSec.toInt())

        if (upNextOverlay.visibility != View.VISIBLE) {
            upNextOverlay.alpha = 0f
            upNextOverlay.visibility = View.VISIBLE
            upNextOverlay.animate().alpha(1f).setDuration(180L).start()
            btnUpNextPlay.post {
                if (isUpNextVisible) btnUpNextPlay.requestFocus()
            }
        }
    }

    private fun hideUpNextOverlay() {
        if (upNextOverlay.visibility != View.VISIBLE) return
        upNextOverlay.animate().cancel()
        upNextOverlay.visibility = View.GONE
    }

    private fun playNextEpisode(target: EpisodeItem) {
        hideUpNextOverlay()
        upNextDismissed = false
        nextEpisode = null
        currentItemType = "episode"
        currentExternalId = target.externalId
        currentCmd = target.cmd.takeIf { it.isNotBlank() }
        currentSeasonNum = target.seasonNum
        currentEpisodeNum = target.episodeNum
        currentSubtitle = target.title
        populateMetadata()
        resolveAndPlayCurrent(resumeOverrideSec = 0L)
    }

    // ---- 100% Minimal-Remote Key Handling (D-pad + Short OK + Back + Hardware Keys) ----

    private fun handleBackNavigation() {
        when {
            errorOverlay.visibility == View.VISIBLE -> exitPlayer()
            isChannelListVisible -> dismissChannelListDrawer(restoreFocus = true)
            isTrackPickerVisible -> dismissTrackPicker(restoreFocus = true)
            isUpNextVisible -> {
                upNextDismissed = true
                hideUpNextOverlay()
            }
            isHudVisible -> hideHud()
            else -> exitPlayer()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        // Consume matching ACTION_UP for keys already consumed on ACTION_DOWN (prevents phantom clicks)
        if (event.action == KeyEvent.ACTION_UP) {
            if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
                suppressNextOkActionUp
            ) {
                suppressNextOkActionUp = false
                return true
            }
            if ((keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) &&
                suppressNextBackActionUp
            ) {
                suppressNextBackActionUp = false
                return true
            }
        }

        // 1. Error overlay modal (supports Live TV D-pad & CH+/CH- zapping!)
        if (errorOverlay.visibility == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextBackActionUp = true
                    exitPlayer()
                }
                return true
            }
            if (isLive && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP || keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    queueChannelZap(+1)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    queueChannelZap(-1)
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }

        // 2a. Left-side Live TV Mini Channel Drawer modal
        if (isChannelListVisible) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                        suppressNextBackActionUp = true
                    }
                    dismissChannelListDrawer(restoreFocus = true)
                }
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                return true
            }
            if (channelListItems.childCount == 0 &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextOkActionUp = true
                    dismissChannelListDrawer(restoreFocus = true)
                }
                return true
            }
            if (handleHardwareMediaKey(event)) return true
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) &&
                channelListItems.childCount > 0 &&
                !isDescendantFocused(channelListItems)
            ) {
                channelListItems.getChildAt(0).requestFocus()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 2b. Audio / Subtitles track picker overlay modal
        if (isTrackPickerVisible) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextBackActionUp = true
                    dismissTrackPicker(restoreFocus = true)
                }
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                return true
            }
            if (trackPickerList.childCount == 0 &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextOkActionUp = true
                    dismissTrackPicker(restoreFocus = true)
                }
                return true
            }
            if (handleHardwareMediaKey(event)) return true
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) &&
                trackPickerList.childCount > 0 &&
                !isDescendantFocused(trackPickerList)
            ) {
                trackPickerList.getChildAt(0).requestFocus()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 2c. Up Next Series Episode overlay
        if (isUpNextVisible) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextBackActionUp = true
                    upNextDismissed = true
                    hideUpNextOverlay()
                }
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                    keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
                !btnUpNextPlay.hasFocus() && !btnUpNextDismiss.hasFocus()
            ) {
                btnUpNextPlay.requestFocus()
                return true
            }
            if (handleHardwareMediaKey(event)) return true
            return super.dispatchKeyEvent(event)
        }

        // 3. Initial loading overlay
        if (loadingOverlay.visibility == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextBackActionUp = true
                    exitPlayer()
                }
                return true
            }
            if (isLive && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                when (keyCode) {
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> {
                        queueChannelZap(+1)
                        return true
                    }
                    KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        queueChannelZap(-1)
                        return true
                    }
                }
            }
            return true
        }

        // 4. Dedicated hardware remote keys (work seamlessly whether HUD is visible or hidden)
        if (handleHardwareMediaKey(event)) return true

        // 5. HUD visible: BACK hides HUD; D-pad navigates seekbar (VOD) and icon controls cleanly
        if (isHudVisible) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextBackActionUp = true
                    hideHud()
                }
                return true
            }

            if (event.action == KeyEvent.ACTION_DOWN) {
                resetHudAutoHide()
                if (!isLive && playerSeekBarContainer.hasFocus()) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            seekByAccelerated(-1, showScrubberPreview = false)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            seekByAccelerated(+1, showScrubberPreview = false)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            btnPlayPause.requestFocus()
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            suppressNextOkActionUp = true
                            togglePlayPause(showToast = false)
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> return true
                    }
                }
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (!isLive) {
                            playerSeekBarContainer.requestFocus()
                        } else if (allHudButtons().none { it.hasFocus() }) {
                            btnPlayPause.requestFocus()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (allHudButtons().none { it.hasFocus() }) {
                            btnPlayPause.requestFocus()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (allHudButtons().none { it.hasFocus() } && !playerSeekBarContainer.hasFocus()) {
                            btnPlayPause.requestFocus()
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (allHudButtons().none { it.hasFocus() } && !playerSeekBarContainer.hasFocus()) {
                            suppressNextOkActionUp = true
                            btnPlayPause.requestFocus()
                            return true
                        }
                    }
                }
            }
            return super.dispatchKeyEvent(event)
        }

        // 6. HUD & overlays hidden (minimal-remote immersive controls)
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextBackActionUp = true
                    exitPlayer()
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    suppressNextOkActionUp = true
                    showHud(autoHide = exoPlayer?.isPlaying == true, focusTarget = btnPlayPause)
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (isLive) {
                        if (event.repeatCount == 0) {
                            openChannelListDrawer(returnFocus = null)
                        }
                    } else {
                        seekByAccelerated(-1, showScrubberPreview = true)
                    }
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (isLive) {
                        if (event.repeatCount == 0) {
                            showHud(autoHide = exoPlayer?.isPlaying == true, focusTarget = btnPlayPause)
                        }
                    } else {
                        seekByAccelerated(+1, showScrubberPreview = true)
                    }
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (isLive) {
                        queueChannelZap(+1)
                    } else {
                        showHud(autoHide = exoPlayer?.isPlaying == true, focusTarget = btnPlayPause)
                    }
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (isLive) {
                        queueChannelZap(-1)
                    } else {
                        showHud(autoHide = exoPlayer?.isPlaying == true, focusTarget = btnPlayPause)
                    }
                }
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun handleHardwareMediaKey(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val handledKey = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_MENU -> true
            else -> false
        }
        if (!handledKey) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true

        val player = exoPlayer
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_SPACE -> {
                if (event.repeatCount == 0) {
                    togglePlayPause(showToast = true)
                }
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (event.repeatCount == 0 && player != null) {
                    resumePlayback()
                    showFeedback(getString(R.string.player_playing))
                    if (isHudVisible) resetHudAutoHide()
                }
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (event.repeatCount == 0 && player != null) {
                    player.pause()
                    showFeedback(getString(R.string.player_paused))
                    showHud(autoHide = false, focusTarget = btnPlayPause)
                }
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (!isLive) {
                    seekByAccelerated(+1, showScrubberPreview = !isHudVisible)
                }
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (!isLive) {
                    seekByAccelerated(-1, showScrubberPreview = !isHudVisible)
                }
            }
            KeyEvent.KEYCODE_CHANNEL_UP -> {
                if (isLive && event.repeatCount == 0) {
                    queueChannelZap(+1)
                }
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (isLive && event.repeatCount == 0) {
                    queueChannelZap(-1)
                }
            }
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_MENU -> {
                if (event.repeatCount == 0) {
                    toggleHud()
                }
            }
        }
        return true
    }

    private fun isDescendantFocused(container: View): Boolean {
        var view = currentFocus
        while (view != null) {
            if (view === container) return true
            view = view.parent as? View
        }
        return false
    }

    private fun togglePlayPause(showToast: Boolean) {
        val player = exoPlayer ?: return
        if (player.playWhenReady) {
            player.pause()
            updatePlayPauseButtonVisual()
            refreshFocusedMicroLabelIfNeeded()
            if (showToast) showFeedback(getString(R.string.player_paused))
            if (!isTrackPickerVisible) {
                showHud(autoHide = false, focusTarget = btnPlayPause)
            }
        } else {
            resumePlayback()
            updatePlayPauseButtonVisual()
            refreshFocusedMicroLabelIfNeeded()
            if (showToast) showFeedback(getString(R.string.player_playing))
            if (isHudVisible) {
                resetHudAutoHide()
            }
        }
    }

    private fun resumePlayback() {
        val player = exoPlayer ?: return
        if (PlaybackResumePolicy.needsFreshLink(pausedAtMs, android.os.SystemClock.elapsedRealtime(), isLive)) {
            captureCurrentPosition()
            saveProgressAsync()
            resolveAndPlayCurrent(resumeOverrideSec = lastKnownPositionSec, bypassPrefetch = true)
        } else {
            pausedAtMs = null
            if (isLive && player.isCurrentMediaItemLive) player.seekToDefaultPosition()
            player.play()
        }
    }

    private fun toggleHud() {
        if (loadingOverlay.visibility == View.VISIBLE || errorOverlay.visibility == View.VISIBLE) return
        if (isHudVisible) {
            hideHud()
        } else {
            showHud(autoHide = exoPlayer?.isPlaying == true, focusTarget = btnPlayPause)
        }
    }

    private fun seekByAccelerated(direction: Int, showScrubberPreview: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastSeekEventMs <= SEEK_ACCEL_WINDOW_MS && lastSeekDirection == direction) {
            consecutiveSeekTaps++
        } else {
            consecutiveSeekTaps = 1
        }
        lastSeekEventMs = now
        lastSeekDirection = direction
        val stepMs = when {
            consecutiveSeekTaps >= 8 -> SEEK_STEP_FAST_MS
            consecutiveSeekTaps >= 4 -> SEEK_STEP_MED_MS
            else -> SEEK_STEP_MS
        }
        seekBy(direction * stepMs, showScrubberPreview)
    }

    private fun seekBy(deltaMs: Long, showScrubberPreview: Boolean) {
        val player = exoPlayer ?: return
        if (isLive) return

        val duration = player.duration
        val rawTarget = player.currentPosition + deltaMs
        val clamped = when {
            rawTarget < 0L -> 0L
            duration != C.TIME_UNSET && duration > 0L && rawTarget > duration -> duration
            else -> rawTarget
        }
        player.seekTo(clamped)
        captureCurrentPosition()
        updateHudMetrics()

        val secDelta = deltaMs / 1000L
        accumulatedSeekSec = if (
            (accumulatedSeekSec > 0 && secDelta > 0) ||
            (accumulatedSeekSec < 0 && secDelta < 0)
        ) {
            accumulatedSeekSec + secDelta
        } else {
            secDelta
        }
        val sign = if (accumulatedSeekSec >= 0) "+" else "-"
        val absSec = kotlin.math.abs(accumulatedSeekSec)
        val deltaLabel = if (absSec >= 60L) {
            val mins = absSec / 60L
            val remSec = absSec % 60L
            if (remSec > 0L) "${sign}${mins}m ${remSec}s" else "${sign}${mins}m"
        } else {
            "${sign}${absSec}s"
        }
        val pillText = "$deltaLabel • ${formatTime(clamped)}"
        showFeedback(pillText, durationMs = FEEDBACK_TOAST_MS, keepAccumulatedSeek = true)

        if (showScrubberPreview && !isHudVisible) {
            showBriefScrubberPreview(clamped, duration)
        } else if (isHudVisible) {
            resetHudAutoHide()
        }
    }

    private fun showBriefScrubberPreview(positionMs: Long, durationMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        seekPreviewProgress.progress = if (safeDur > 0L) {
            ((safePos * 1000L) / safeDur).toInt().coerceIn(0, 1000)
        } else {
            0
        }
        val bufferedMs = exoPlayer?.bufferedPosition?.coerceAtLeast(0L) ?: 0L
        seekPreviewProgress.secondaryProgress = if (safeDur > 0L) {
            ((bufferedMs * 1000L) / safeDur).toInt().coerceIn(0, 1000)
        } else {
            0
        }
        seekPreviewPosition.text = formatTime(safePos)
        seekPreviewDuration.text = if (safeDur > 0L) formatTime(safeDur) else "--:--"

        updateSubtitleLift(lifted = true)
        seekPreviewOverlay.animate().cancel()
        if (seekPreviewOverlay.visibility != View.VISIBLE) {
            seekPreviewOverlay.alpha = 0f
            seekPreviewOverlay.visibility = View.VISIBLE
        }
        seekPreviewOverlay.animate().alpha(1f).setDuration(140L).start()

        mainHandler.removeCallbacks(hideSeekPreviewRunnable)
        mainHandler.postDelayed(hideSeekPreviewRunnable, SEEK_PREVIEW_HIDE_MS)
    }

    private fun showHud(autoHide: Boolean, focusTarget: View? = btnPlayPause) {
        if (loadingOverlay.visibility == View.VISIBLE || errorOverlay.visibility == View.VISIBLE) return
        hideZapBanner(immediate = true)
        hideUpNextOverlay()
        mainHandler.removeCallbacks(hideSeekPreviewRunnable)
        seekPreviewOverlay.animate().cancel()
        seekPreviewOverlay.visibility = View.GONE

        configureHudControlsForMode()
        updateHudMetrics()
        updatePlayStateBadge()
        updatePlayPauseButtonVisual()
        updateFavoriteButtonVisual()
        updateSubtitleLift(lifted = true)

        hudOverlay.animate().cancel()
        if (hudOverlay.visibility != View.VISIBLE) {
            hudOverlay.alpha = 0f
            hudOverlay.visibility = View.VISIBLE
        }
        hudOverlay.animate().alpha(1f).setDuration(180L).start()
        startHudTickLoop()

        val target = focusTarget?.takeIf { it.visibility == View.VISIBLE } ?: btnPlayPause
        target.post {
            if (isHudVisible && !isTrackPickerVisible && !isChannelListVisible) {
                target.requestFocus()
                showFocusedMicroLabel(target)
            }
        }

        mainHandler.removeCallbacks(hideHudRunnable)
        if (autoHide && exoPlayer?.isPlaying == true && !isTrackPickerVisible && !isChannelListVisible) {
            mainHandler.postDelayed(hideHudRunnable, HUD_AUTO_HIDE_MS)
        }
    }

    private fun hideHud(immediate: Boolean = false) {
        mainHandler.removeCallbacks(hideHudRunnable)
        stopHudTickLoop()
        playerSeekBarContainer.clearFocus()
        allHudButtons().forEach {
            it.clearFocus()
            it.scaleX = 1.0f
            it.scaleY = 1.0f
        }
        focusedControlLabel.animate().cancel()
        focusedControlLabel.alpha = 0f
        focusedControlLabel.visibility = View.INVISIBLE

        if (seekPreviewOverlay.visibility != View.VISIBLE) {
            updateSubtitleLift(lifted = false)
        }

        hudOverlay.animate().cancel()
        if (immediate) {
            hudOverlay.alpha = 0f
            hudOverlay.visibility = View.GONE
        } else if (hudOverlay.visibility == View.VISIBLE) {
            hudOverlay.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction { hudOverlay.visibility = View.GONE }
                .start()
        }
    }

    private fun resetHudAutoHide() {
        mainHandler.removeCallbacks(hideHudRunnable)
        if (isHudVisible && !isTrackPickerVisible && !isChannelListVisible && exoPlayer?.isPlaying == true) {
            mainHandler.postDelayed(hideHudRunnable, HUD_AUTO_HIDE_MS)
        }
    }

    private fun showFeedback(
        text: String,
        durationMs: Long = FEEDBACK_TOAST_MS,
        keepAccumulatedSeek: Boolean = false
    ) {
        if (!keepAccumulatedSeek) {
            accumulatedSeekSec = 0L
        }
        seekFeedback.text = text
        seekFeedback.animate().cancel()
        if (seekFeedback.visibility != View.VISIBLE) {
            seekFeedback.alpha = 0f
            seekFeedback.visibility = View.VISIBLE
        }
        seekFeedback.animate().alpha(1f).setDuration(110L).start()
        mainHandler.removeCallbacks(hideSeekFeedbackRunnable)
        mainHandler.postDelayed(hideSeekFeedbackRunnable, durationMs)
    }

    private fun updatePlayPauseButtonVisual() {
        val playing = exoPlayer?.isPlaying == true
        btnPlayPause.setImageResource(
            if (playing) R.drawable.player_ic_pause else R.drawable.player_ic_play
        )
        btnPlayPause.contentDescription = getString(
            if (playing) R.string.player_action_pause else R.string.player_action_play
        )
    }

    private fun updatePlayStateBadge() {
        val player = exoPlayer ?: return
        when {
            player.playbackState == Player.STATE_BUFFERING -> {
                playerStateBadge.setText(R.string.player_buffering)
                playerStateBadge.visibility = View.VISIBLE
            }
            !player.isPlaying && player.playbackState == Player.STATE_READY -> {
                playerStateBadge.setText(R.string.player_paused)
                playerStateBadge.visibility = View.VISIBLE
            }
            else -> {
                playerStateBadge.visibility = View.GONE
            }
        }
    }

    private fun updateLiveTimelineDisplay() {
        val prog = currentLiveProgram
        if (prog != null && prog.endTs > prog.startTs) {
            val nowSec = System.currentTimeMillis() / 1000L
            val pct = (((nowSec - prog.startTs).toDouble() / (prog.endTs - prog.startTs).toDouble()) * 1000.0)
                .toInt()
                .coerceIn(0, 1000)
            playerProgressBar.progress = pct
            playerProgressBar.secondaryProgress = 1000
            playerPosition.text = formatClockSec(prog.startTs)
            playerDuration.text = formatClockSec(prog.endTs)
        } else {
            playerProgressBar.progress = 1000
            playerProgressBar.secondaryProgress = 1000
            playerPosition.text = getString(R.string.player_live)
            playerDuration.text = ""
        }
    }

    private fun updateHudMetrics() {
        val player = exoPlayer ?: return
        if (isLive) {
            updateLiveTimelineDisplay()
            return
        }

        val posMs = player.currentPosition.coerceAtLeast(0L)
        val durMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val bufMs = player.bufferedPosition.coerceAtLeast(0L)
        lastKnownPositionSec = posMs / 1000L

        if (durMs > 0L) {
            lastKnownDurationSec = durMs / 1000L
            playerProgressBar.progress = ((posMs * 1000L) / durMs).toInt().coerceIn(0, 1000)
            playerProgressBar.secondaryProgress = ((bufMs * 1000L) / durMs).toInt().coerceIn(0, 1000)
        } else {
            playerProgressBar.progress = 0
            playerProgressBar.secondaryProgress = 0
        }

        val posText = formatTime(posMs)
        val durText = if (durMs > 0L) formatTime(durMs) else "--:--"
        playerPosition.text = posText
        playerDuration.text = durText
        badgeTimePill.text = "$posText / $durText"
    }

    private fun captureCurrentPosition(markEnded: Boolean = false) {
        if (isLive) {
            lastKnownPositionSec = 0L
            lastKnownDurationSec = 0L
            return
        }
        val player = exoPlayer ?: return
        val posSec = player.currentPosition.coerceAtLeast(0L) / 1000L
        val durSec = player.duration
            .takeIf { it != C.TIME_UNSET && it > 0L }
            ?.let { it / 1000L }
            ?: lastKnownDurationSec
        lastKnownDurationSec = durSec
        lastKnownPositionSec = if (markEnded && durSec > 0L) durSec else posSec
    }

    private fun saveProgressAsync(completedOverride: Boolean? = null) {
        if (!hasPlaybackStarted || currentExternalId.isBlank()) return

        val live = isLive
        val snapshotProfileId = activeProfileId
        val snapshotItemType = currentItemType
        val snapshotExternalId = currentExternalId
        val snapshotSeriesId = currentSeriesExternalId
        val snapshotSeason = currentSeasonNum
        val snapshotEpisode = currentEpisodeNum
        val snapshotTitle = currentTitle
        val snapshotPoster = currentPoster
        val snapshotPosSec = if (live) 0L else lastKnownPositionSec.coerceAtLeast(0L)
        val snapshotDurSec = if (live) 0L else lastKnownDurationSec.coerceAtLeast(0L)
        val snapshotCompleted = if (live) false else completedOverride

        progressSaveScope.launch {
            withContext(NonCancellable) {
                try {
                    repository.saveWatchProgress(
                        itemType = snapshotItemType,
                        externalId = snapshotExternalId,
                        positionSec = snapshotPosSec,
                        durationSec = snapshotDurSec,
                        seriesExternalId = snapshotSeriesId,
                        seasonNum = snapshotSeason,
                        episodeNum = snapshotEpisode,
                        title = snapshotTitle,
                        poster = snapshotPoster,
                        completedOverride = snapshotCompleted,
                        profileId = snapshotProfileId
                    )
                } catch (_: Exception) {
                    // Non-fatal: never crash playback or exit if local DB write fails
                }
            }
        }
    }

    private fun formatStalkerError(e: StalkerException): String {
        val msg = e.message?.trim().orEmpty().ifBlank { "Couldn't start playback." }
        val block = e.blockMsg?.trim().orEmpty()
        return if (block.isNotBlank() && !msg.contains(block, ignoreCase = true)) {
            "$msg\n$block"
        } else {
            msg
        }
    }

    private fun showPlaybackError(message: String, errorCode: String? = null) {
        stopWatchdogLoop()
        loadingOverlay.visibility = View.GONE
        bufferingIndicator.visibility = View.GONE
        hideReconnectPill()
        hideHud(immediate = true)
        dismissTrackPicker(restoreFocus = false)
        dismissChannelListDrawer(restoreFocus = false)
        hideUpNextOverlay()
        hideZapBanner(immediate = true)

        val cleanCode = errorCode?.trim().orEmpty()
        errorCodeBadge.visibility = View.GONE

        val (hintTitle, hintDetail) = DiagnosticsLog.plainLanguageHint(cleanCode.ifBlank { null }, message)
        errorMessage.text = hintTitle.ifBlank { getString(R.string.player_error_title) }
        if (hintDetail.isNotBlank()) {
            errorHint.text = hintDetail
            errorHint.visibility = View.VISIBLE
        } else {
            errorHint.visibility = View.GONE
        }

        if (isLive) {
            btnNextChannelError.visibility = View.VISIBLE
            btnRetry.nextFocusRightId = btnNextChannelError.id
            btnNextChannelError.nextFocusLeftId = btnRetry.id
            btnNextChannelError.nextFocusRightId = btnClose.id
            btnClose.nextFocusLeftId = btnNextChannelError.id
        } else {
            btnNextChannelError.visibility = View.GONE
            btnRetry.nextFocusRightId = btnClose.id
            btnClose.nextFocusLeftId = btnRetry.id
        }

        errorOverlay.visibility = View.VISIBLE
        btnRetry.post { btnRetry.requestFocus() }
    }

    private fun exitPlayer(completedOverride: Boolean? = null) {
        if (isExiting) return
        isExiting = true

        cancelPendingZaps()
        liveRetryJob?.cancel()
        resolveJob?.cancel()
        favoriteJob?.cancel()
        channelDrawerJob?.cancel()
        upNextLookupJob?.cancel()
        if (hasPlaybackStarted) {
            captureCurrentPosition(markEnded = completedOverride == true)
            saveProgressAsync(completedOverride = completedOverride)
        }
        releasePlayer(clearFeedback = true)
        finish()
    }

    private fun releasePlayer(clearFeedback: Boolean = false) {
        liveRetryJob?.cancel()
        hideReconnectPill()
        hideZapBanner(immediate = true)
        dismissTrackPicker(restoreFocus = false)
        dismissChannelListDrawer(restoreFocus = false)
        hideUpNextOverlay()
        stopAndReleasePlayerForSwitch(clearFeedback = clearFeedback)
    }

    override fun onPause() {
        super.onPause()
        stopWatchdogLoop()
        if (!isExiting) {
            if (hasPlaybackStarted) {
                captureCurrentPosition()
                saveProgressAsync()
            }
            exoPlayer?.pause()
        }
    }

    override fun onStop() {
        super.onStop()
        stopWatchdogLoop()
        if (!isExiting) {
            wasStoppedInBackground = true
            cancelPendingZaps()
            liveRetryJob?.cancel()
            resolveJob?.cancel()
            releasePlayer(clearFeedback = true)
        }
    }

    override fun onDestroy() {
        cancelPendingZaps()
        liveRetryJob?.cancel()
        resolveJob?.cancel()
        favoriteJob?.cancel()
        channelDrawerJob?.cancel()
        upNextLookupJob?.cancel()
        stopWatchdogLoop()
        if (!isExiting && hasPlaybackStarted) {
            captureCurrentPosition()
            saveProgressAsync()
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        releasePlayer(clearFeedback = true)
        super.onDestroy()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    private fun formatClockSec(epochSec: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault()).apply {
            timeZone = TimeZone.getDefault()
        }
        return sdf.format(Date(epochSec * 1000L))
    }

    companion object {
        const val EXTRA_ITEM_TYPE = "extra_item_type"
        const val EXTRA_EXTERNAL_ID = "extra_external_id"
        const val EXTRA_CMD = "extra_cmd"
        const val EXTRA_EPISODE_NUM = "extra_episode_num"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_POSTER = "extra_poster"
        const val EXTRA_CATEGORY_EXTERNAL_ID = "extra_category_external_id"

        private const val SEEK_STEP_MS = 10_000L
        private const val SEEK_STEP_MED_MS = 30_000L
        private const val SEEK_STEP_FAST_MS = 60_000L
        private const val SEEK_ACCEL_WINDOW_MS = 700L
        private const val UP_NEXT_WINDOW_MS = 30_000L
        private const val HUD_AUTO_HIDE_MS = 4_500L
        private const val SEEK_PREVIEW_HIDE_MS = 1_800L
        private const val FEEDBACK_TOAST_MS = 1_100L
        private const val ZAP_DEBOUNCE_MS = 350L
        private const val ZAP_BANNER_HIDE_MS = 2_400L
        private const val PROGRESS_SAVE_INTERVAL_MS = 10_000L
        private const val WATCHDOG_INTERVAL_MS = 90_000L
        private const val LIVE_TARGET_BUFFER_BYTES = 20 * 1024 * 1024
        private const val VOD_TARGET_BUFFER_BYTES = 36 * 1024 * 1024

        private val LIVE_RETRY_DELAYS_MS = longArrayOf(500L, 2_000L, 5_000L)

        private val aspectModes = intArrayOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        )

        private val progressSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val playbackOkHttpClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
