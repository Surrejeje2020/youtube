package io.github.surrejeje2020.iscrizioni.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import io.github.surrejeje2020.iscrizioni.MainActivity
import io.github.surrejeje2020.iscrizioni.data.AutoSuggestions
import io.github.surrejeje2020.iscrizioni.data.ErrorLog
import io.github.surrejeje2020.iscrizioni.data.GoogleAuth
import io.github.surrejeje2020.iscrizioni.data.GoogleAuthException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Riceve il ritorno dalla pagina di accesso di Google e torna alle Impostazioni. */
class OAuthRedirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val app = applicationContext
        if (uri != null) {
            CoroutineScope(Dispatchers.Main).launch {
                val message = try {
                    "Connected to channel ${GoogleAuth.finish(app, uri).title}"
                } catch (e: GoogleAuthException) {
                    ErrorLog.add("Google sign-in", e.message.orEmpty())
                    e.message
                } catch (e: Exception) {
                    ErrorLog.add("Google sign-in", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
                    "Sign-in failed: ${e.javaClass.simpleName}"
                }
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            }
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(AutoSuggestions.EXTRA_OPEN_TAB, Tab.Impostazioni.name)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
        finish()
    }
}
