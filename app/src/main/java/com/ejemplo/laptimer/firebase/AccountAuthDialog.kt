package com.ejemplo.laptimer.firebase

import android.content.Context
import android.text.InputType
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.ejemplo.laptimer.R

object AccountAuthDialog {
    fun show(context: Context, onAuthChanged: () -> Unit) {
        val email = EditText(context).apply { hint = "Email"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val password = EditText(context).apply { hint = "Password"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val currentEmail = FirebaseAuthManager.currentEmail()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 8, 32, 0)
            addView(TextView(context).apply { text = "Current: ${currentEmail?.takeIf { it.isNotBlank() } ?: "Guest (Anonymous)"}" })
            addView(email)
            addView(password)
        }
        val dialog = AlertDialog.Builder(context, R.style.Theme_LapTimer_Dialog)
            .setTitle("Account").setView(box).setNegativeButton("Cancel", null).create()
        email.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.setOnShowListener {
            val signIn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            signIn.text = "SIGN IN"
            signIn.setOnClickListener { authenticate(context, dialog, email, password, true, onAuthChanged) }
            val create = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            create.text = "CREATE ACCOUNT"
            create.setOnClickListener { authenticate(context, dialog, email, password, false, onAuthChanged) }
            val reset = Button(context).apply { text = "RESET PASSWORD" }
            box.addView(reset)
            reset.setOnClickListener {
                FirebaseAuthManager.sendPasswordReset(email.text.toString()) { ok, error ->
                    Toast.makeText(context, if (ok) error ?: "Password reset email sent" else "Authentication failed: ${error ?: "Unknown error"}", Toast.LENGTH_LONG).show()
                }
            }
            if (!currentEmail.isNullOrBlank()) {
                val signOut = Button(context).apply { text = "SIGN OUT" }
                box.addView(signOut)
                signOut.setOnClickListener {
                    FirebaseAuthManager.signOutAndFallbackAnonymous { ok, error ->
                        Toast.makeText(context, if (ok) "Signed out" else "Authentication failed: ${error ?: "Unknown error"}", Toast.LENGTH_LONG).show()
                        if (ok) { dialog.dismiss(); onAuthChanged() }
                    }
                }
            }
        }
        dialog.show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }

    private fun authenticate(context: Context, dialog: AlertDialog, email: EditText, password: EditText, signIn: Boolean, changed: () -> Unit) {
        val result: (Boolean, String?) -> Unit = { ok, error ->
            Toast.makeText(context, if (ok) if (signIn) "Signed in" else "Account created" else "Authentication failed: ${error ?: "Unknown error"}", Toast.LENGTH_LONG).show()
            if (ok) { dialog.dismiss(); changed() }
        }
        if (signIn) FirebaseAuthManager.signInWithEmail(email.text.toString(), password.text.toString(), result)
        else FirebaseAuthManager.registerWithEmail(email.text.toString(), password.text.toString(), result)
    }
}