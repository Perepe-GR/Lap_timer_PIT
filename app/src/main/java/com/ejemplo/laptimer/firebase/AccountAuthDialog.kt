package com.ejemplo.laptimer.firebase

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.ejemplo.laptimer.R

object AccountAuthDialog {
    fun show(context: Context, onAuthChanged: () -> Unit) {
        val email = FirebaseAuthManager.currentEmail()
        val identity = if (email.isNullOrBlank()) "Guest (Anonymous)" else "Signed in: $email"
        val actions = mutableListOf("SIGN IN", "CREATE ACCOUNT", "RESET PASSWORD")
        if (!email.isNullOrBlank()) actions.add("SIGN OUT")
        AlertDialog.Builder(context, R.style.Theme_LapTimer_Dialog)
            .setTitle("Account")
            .setMessage(identity)
            .setItems(actions.toTypedArray()) { _, which ->
                when (which) {
                    0 -> credentials(context, "Sign In", true, onAuthChanged)
                    1 -> credentials(context, "Create Account", false, onAuthChanged)
                    2 -> reset(context, onAuthChanged)
                    3 -> FirebaseAuthManager.signOutAndFallbackAnonymous { ok, error ->
                        result(context, ok, error ?: "Signed out", onAuthChanged)
                    }
                }
            }.show()
    }

    private fun credentials(context: Context, title: String, signIn: Boolean, changed: () -> Unit) {
        val email = EditText(context).apply { hint = "Email"; inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val pass = EditText(context).apply { hint = "Password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 0, 32, 0); addView(email); addView(pass) }
        AlertDialog.Builder(context, R.style.Theme_LapTimer_Dialog).setTitle(title).setView(box)
            .setPositiveButton(if (signIn) "SIGN IN" else "CREATE ACCOUNT") { _, _ ->
                val done: (Boolean, String?) -> Unit = { ok, error -> result(context, ok, error ?: "$title successful", changed) }
                if (signIn) FirebaseAuthManager.signInWithEmail(email.text.toString(), pass.text.toString(), done)
                else FirebaseAuthManager.registerWithEmail(email.text.toString(), pass.text.toString(), done)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun reset(context: Context, changed: () -> Unit) {
        val email = EditText(context).apply { hint = "Email"; inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        AlertDialog.Builder(context, R.style.Theme_LapTimer_Dialog).setTitle("Reset Password").setView(email)
            .setPositiveButton("Send") { _, _ ->
                FirebaseAuthManager.sendPasswordReset(email.text.toString()) { ok, error ->
                    result(context, ok, error ?: "Password reset email sent", changed)
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun result(context: Context, ok: Boolean, message: String, changed: () -> Unit) {
        Toast.makeText(context, if (ok) message else "Authentication failed: $message", Toast.LENGTH_LONG).show()
        if (ok) changed()
    }
}