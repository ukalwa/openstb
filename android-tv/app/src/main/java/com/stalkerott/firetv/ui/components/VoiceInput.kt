package com.stalkerott.firetv.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

fun isVoiceRecognitionAvailable(context: Context): Boolean {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    val hasActivity = runCatching {
        intent.resolveActivity(context.packageManager) != null
    }.getOrDefault(false)
    val hasService = runCatching {
        SpeechRecognizer.isRecognitionAvailable(context)
    }.getOrDefault(false)
    return hasActivity || hasService
}

/**
 * Launches Android's system voice-search overlay (works natively on Google TV / Chromecast /
 * Android TV and Fire TV devices exposing ACTION_RECOGNIZE_SPEECH). If the platform has no
 * callable third-party speech activity, invokes [onFallbackToKeyboard] so the caller can open
 * the system IME where the remote's hardware Mic button dictates directly.
 */
@Composable
fun rememberVoiceInputLauncher(
    prompt: String,
    onResult: (String) -> Unit,
    onFallbackToKeyboard: () -> Unit = {}
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            val matches = activityResult.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull { !it.isNullOrBlank() }?.trim()
            if (!spoken.isNullOrBlank()) {
                onResult(spoken)
            }
        }
    }

    return remember(context, prompt, launcher, onFallbackToKeyboard) {
        {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            val canResolve = runCatching {
                intent.resolveActivity(context.packageManager) != null
            }.getOrDefault(false)

            if (!canResolve) {
                onFallbackToKeyboard()
            } else {
                val launched = runCatching {
                    launcher.launch(intent)
                    true
                }.getOrDefault(false)
                if (!launched) {
                    onFallbackToKeyboard()
                }
            }
        }
    }
}
