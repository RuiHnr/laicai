package de.laicai.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import de.laicai.app.ui.App
import de.laicai.app.ui.LaicaiTheme

class MainActivity : FragmentActivity() {
    private val model by viewModels<AppModel>()
    private var locked by mutableStateOf(true)
    private var phoneHasLock by mutableStateOf(true)
    private var asking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Keeps your numbers out of the app switcher.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        else if (!BuildConfig.DEBUG) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) takeAnswer(intent)
        setContent {
            LaicaiTheme { App(model, locked, phoneHasLock, ::unlockByHand) { title, action -> confirm(title, action) } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeAnswer(intent)
    }

    /** The browser hands over the address it was sent to after you approved the access to an account. */
    private fun takeAnswer(intent: Intent) {
        val address = intent.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        model.online?.comeBack(address)
    }

    override fun onStart() {
        super.onStart()
        model.banks?.onScreen = true
        phoneHasLock = AppLock.phoneHasLock(this)
        if (SystemClock.elapsedRealtime() - leftAt > RELOCK_AFTER_MS) unlocked = false
        locked = phoneHasLock && !unlocked
    }

    override fun onResume() {
        super.onResume()
        if (locked) unlock()
    }

    override fun onStop() {
        super.onStop()
        model.banks?.onScreen = false
        leftAt = SystemClock.elapsedRealtime()
    }

    private fun unlock() = confirm("Unlock Laicai") {
        unlocked = true
        locked = false
    }

    /** The button must always work, even if the system dropped an earlier prompt without telling us. */
    private fun unlockByHand() {
        asking = false
        unlock()
    }

    private fun confirm(title: String, action: () -> Unit) {
        if (asking) return
        asking = true
        AppLock.ask(this, title) { ok ->
            asking = false
            if (ok) action()
        }
    }

    private companion object {
        /** Long enough to approve something in a bank's app or to pick a file. */
        const val RELOCK_AFTER_MS = 2 * 60 * 1000L

        /** Kept for as long as the process lives, so turning the phone doesn't lock the app. */
        var unlocked = false
        var leftAt = 0L
    }
}
