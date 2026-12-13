package com.milad.micloner.space

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.milad.micloner.MiClonerApp
import com.milad.micloner.R
import kotlinx.coroutines.launch

/**
 * Opens an app inside its parallel space: from a home-screen shortcut or from the Space tab.
 * A locked app asks for the fingerprint / screen lock first (Mi Parallel's own app lock for the space).
 */
class SpaceLaunchActivity : AppCompatActivity() {
    companion object {
        const val ACTION = "com.miladi.miparallel.space.LAUNCH"
        const val EXTRA_PKG = "space_pkg"
        const val EXTRA_USER = "space_user"
        /** Set by the Space tab when the user already passed the lock there. */
        const val EXTRA_UNLOCKED = "space_unlocked"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PKG)
        val user = intent.getIntExtra(EXTRA_USER, 0)
        val store = (application as MiClonerApp).space
        if (pkg.isNullOrBlank() || store == null || !store.available) {
            Toast.makeText(this, R.string.space_unavailable_short, Toast.LENGTH_LONG).show()
            finish(); return
        }
        if (store.isLocked(pkg, user) && !intent.getBooleanExtra(EXTRA_UNLOCKED, false)) unlockThen { open(store, pkg, user) }
        else open(store, pkg, user)
    }

    private fun open(store: SpaceStore, pkg: String, user: Int) {
        lifecycleScope.launch {
            val ok = store.launch(pkg, user)
            if (!ok) Toast.makeText(this@SpaceLaunchActivity, getString(R.string.space_launch_failed), Toast.LENGTH_LONG).show()
            finish()
            overridePendingTransition(0, 0)
        }
    }

    private fun unlockThen(onOk: () -> Unit) {
        val auth = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            // no screen lock on the phone: the lock cannot be enforced, say so and open
            Toast.makeText(this, R.string.space_lock_no_screen_lock, Toast.LENGTH_LONG).show()
            onOk(); return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { finish() }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.space_lock_title))
                .setSubtitle(getString(R.string.app_name))
                .setAllowedAuthenticators(auth)
                .build()
        )
    }
}
