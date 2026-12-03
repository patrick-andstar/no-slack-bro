package com.studyguard.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.studyguard.app.data.GuardPreferences
import com.studyguard.app.data.GuardStateSnapshot
import com.studyguard.app.ui.HomeScreen
import com.studyguard.app.ui.theme.StudyGuardTheme

class MainActivity : FragmentActivity() {

    companion object {
        const val EXTRA_AUTO_PROMPT_UNLOCK = "extra_auto_prompt_unlock"
        const val EXTRA_AUTO_PROMPT_TAMPER_GRACE = "extra_auto_prompt_tamper_grace"
    }

    private val autoUnlockRequestCounter = mutableIntStateOf(0)
    private val autoTamperGraceRequestCounter = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            val guardPrefs = remember { GuardPreferences(applicationContext) }
            val guardState by guardPrefs.stateFlow.collectAsStateWithLifecycle<GuardStateSnapshot?>(
                initialValue = null
            )
            val autoUnlockTrigger by autoUnlockRequestCounter
            val tamperGraceTrigger by autoTamperGraceRequestCounter

            StudyGuardTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    guardState?.let { state ->
                        HomeScreen(
                            activity = this@MainActivity,
                            state = state,
                            guardPrefs = guardPrefs,
                            autoUnlockTrigger = autoUnlockTrigger,
                            tamperGraceTrigger = tamperGraceTrigger
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_AUTO_PROMPT_UNLOCK, false) == true) {
            intent.removeExtra(EXTRA_AUTO_PROMPT_UNLOCK)
            autoUnlockRequestCounter.intValue++
        }
        if (intent?.getBooleanExtra(EXTRA_AUTO_PROMPT_TAMPER_GRACE, false) == true) {
            intent.removeExtra(EXTRA_AUTO_PROMPT_TAMPER_GRACE)
            autoTamperGraceRequestCounter.intValue++
        }
    }
}
