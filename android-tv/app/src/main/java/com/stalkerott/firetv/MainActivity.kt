package com.stalkerott.firetv

import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.ui.StalkerOttApp
import com.stalkerott.firetv.ui.components.StalkerImageLoader

class MainActivity : ComponentActivity() {

    private lateinit var repository: CatalogRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(AndroidColor.rgb(0x0A, 0x0C, 0x12)))
        enableImmersiveFullscreen()

        repository = CatalogRepository.getInstance(applicationContext)
        StalkerImageLoader.updatePortalConfig(repository.portalConfig.value)

        setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0C12))
            ) {
                StalkerOttApp(
                    repository = repository,
                    onPlayRequest = ::launchPlayer
                )
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        ) {
            StalkerImageLoader.trimMemory(applicationContext)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveFullscreen()
        }
    }

    private fun launchPlayer(target: PlayTarget) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_ITEM_TYPE, target.itemType)
            putExtra(PlayerActivity.EXTRA_EXTERNAL_ID, target.externalId)
            putExtra(PlayerActivity.EXTRA_CMD, target.cmd)
            target.episodeNum?.let { putExtra(PlayerActivity.EXTRA_EPISODE_NUM, it) }
            putExtra(PlayerActivity.EXTRA_TITLE, target.title)
            putExtra(PlayerActivity.EXTRA_POSTER, target.poster)
            target.categoryExternalId?.takeIf { it.isNotBlank() }?.let { catId ->
                putExtra(EXTRA_CATEGORY_EXTERNAL_ID, catId)
                putExtra(EXTRA_CATEGORY_ID, catId)
            }
        }
        startActivity(intent)
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        private const val EXTRA_CATEGORY_EXTERNAL_ID = "extra_category_external_id"
        private const val EXTRA_CATEGORY_ID = "extra_category_id"
    }
}
