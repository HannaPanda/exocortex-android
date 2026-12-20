package io.github.hannapanda.exocortex.assist

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.hannapanda.exocortex.SpikeLog
import io.github.hannapanda.exocortex.ui.AssistPanel
import io.github.hannapanda.exocortex.ui.ExoTheme

/**
 * Native assistant session (path A). Shows a Compose panel in the session window.
 *
 * The session only logs WHICH assist data types arrive, never their content.
 */
class ExoSession(context: Context) :
    VoiceInteractionSession(context), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val info = mutableStateOf("")

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        window?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        SpikeLog.event(context, "session.create")
    }

    override fun onCreateContentView(): View = ComposeView(context).apply {
        setViewTreeLifecycleOwner(this@ExoSession)
        setViewTreeSavedStateRegistryOwner(this@ExoSession)
        setContent {
            ExoTheme {
                AssistPanel(
                    entryPoint = "VoiceInteractionSession",
                    info = info.value,
                    onDismiss = { hide() },
                )
            }
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val invocationType = args?.let { readInvocationType(it) }
        info.value = "flags=${ShowFlags.describe(showFlags)} gesperrt=$locked invocation=$invocationType"
        SpikeLog.event(
            context,
            "session.show",
            "flags" to ShowFlags.describe(showFlags),
            "locked" to locked,
            "invocationType" to invocationType,
            "argKeys" to args?.keySet()?.sorted(),
        )
    }

    override fun onHandleAssist(state: AssistState) {
        SpikeLog.event(
            context,
            "session.assist",
            "index" to "${state.index + 1}/${state.count}",
            "focused" to state.isFocused,
            "hasData" to (state.assistData != null),
            "hasStructure" to (state.assistStructure != null),
            "hasContent" to (state.assistContent != null),
        )
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        SpikeLog.event(
            context,
            "session.screenshot",
            "present" to (screenshot != null),
            "size" to screenshot?.let { "${it.width}x${it.height}" },
        )
    }

    override fun onHide() {
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        SpikeLog.event(context, "session.hide")
        super.onHide()
    }

    override fun onDestroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        SpikeLog.event(context, "session.destroy")
        super.onDestroy()
    }

    private fun readInvocationType(args: Bundle): Any? {
        // Key used by SystemUI/AssistManager on AOSP. Samsung may use other keys:
        // the spike logs all key names to find out.
        return if (args.containsKey("invocation_type")) args.getInt("invocation_type") else null
    }
}
