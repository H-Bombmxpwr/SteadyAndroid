package com.hunter.steady

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import com.hunter.steady.ui.SteadyRoot

/** Deep links (`steady://log-food` etc.) are parked here and consumed once the UI is ready. */
object DeepLinks { val pending = MutableStateFlow<String?>(null) }

class SteadyActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        // Leaving the foreground re-locks every protected area (source: scenePhase .inactive/.background).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { (application as SteadyApp).container.lock.lockAll() }
        })
        setContent { SteadyRoot(this) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "steady") DeepLinks.pending.value = data.host
    }
}
