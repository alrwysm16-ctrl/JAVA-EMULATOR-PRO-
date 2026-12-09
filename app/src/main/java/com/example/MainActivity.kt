package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModelProvider
import com.example.ui.MainAppShell
import com.example.ui.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        ViewModelProvider.AndroidViewModelFactory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val incomingUri: Uri? = if (intent?.action == Intent.ACTION_VIEW) intent.data else null

        setContent {
            MainAppShell(
                viewModel = viewModel,
                initialIncomingUri = incomingUri
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!viewModel.isGamepadCaptureActive) {
            return super.dispatchKeyEvent(event)
        }
        val handled = viewModel.gamepadManager.handleKeyEvent(
            event = event,
            onJ2meKeyDown = { code -> viewModel.engine.sendKeyDown(code) },
            onJ2meKeyUp = { code -> viewModel.engine.sendKeyUp(code) },
            onJ2meKeyRepeat = { code -> viewModel.engine.sendKeyRepeat(code) }
        )
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (!viewModel.isGamepadCaptureActive) {
            return super.dispatchGenericMotionEvent(ev)
        }
        val handled = viewModel.gamepadManager.handleMotionEvent(
            event = ev,
            onJ2meKeyDown = { code -> viewModel.engine.sendKeyDown(code) },
            onJ2meKeyUp = { code -> viewModel.engine.sendKeyUp(code) }
        )
        return if (handled) true else super.dispatchGenericMotionEvent(ev)
    }

    override fun onPause() {
        viewModel.onAppBackgrounded()
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) {
            viewModel.releaseOnFinish()
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            viewModel.engine.releaseAllKeys()
        }
    }
}
