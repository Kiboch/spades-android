package com.kiboch.spades

import android.content.Intent
import android.os.Bundle
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.kiboch.spades.data.NetworkStatusMonitor

class MainActivity : AppCompatActivity() {
    private var networkStatusMonitor: NetworkStatusMonitor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        val motionEnabled = getSharedPreferences("spades_appearance", MODE_PRIVATE).getBoolean("animations", true)
        splash.setOnExitAnimationListener { provider ->
            if (!motionEnabled) {
                provider.remove()
            } else {
                provider.iconView.animate()
                    .rotationBy(360f).scaleX(.72f).scaleY(.72f).alpha(0f)
                    .setDuration(520)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction { provider.remove() }
                    .start()
            }
        }
        super.onCreate(savedInstanceState)
        networkStatusMonitor = NetworkStatusMonitor(applicationContext).also { it.start() }
        enableEdgeToEdge()
        val shared = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty() else ""
        setContent { SpadesApp(sharedLink = shared) }
    }

    override fun onResume() {
        super.onResume()
        networkStatusMonitor?.refresh()
    }

    override fun onDestroy() {
        networkStatusMonitor?.stop()
        networkStatusMonitor = null
        super.onDestroy()
    }
}
