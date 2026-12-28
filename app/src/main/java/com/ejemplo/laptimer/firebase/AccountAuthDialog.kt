package com.ejemplo.laptimer.firebase

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.ejemplo.laptimer.R
import com.ejemplo.laptimer.ThemeManager

object AccountAuthDialog {
    private fun theme(context: Context) = ThemeManager.getTheme(context)

    fun show(context: Context, onAuthChanged: () -> Unit) {
        val currentEmail = FirebaseAuthManager.currentEmail()?.takeIf { it.isNotBlank() }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 12, 32, 8)
            setBackgroundColor(theme(context).cardBg)
        }
        val header = TextView(context).apply {
            text = "Account: ${currentEmail ?: "Guest"}"
            setTextColor(theme(context).text)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
        }
        val email = field(context, "Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val password = field(context, "Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        box.addView(header)
        box.addView(email)
        box.addView(password)
        val dialog = AlertDialog.Builder(context, R.style.Theme_LapTimer_Dialog)
            .setView(box)
            .setPositiveButton("SIGN IN", null)
            .setNeutralButton("CREATE ACCOUNT", null)
            .setNegativeButton("CLOSE", null)
            .create()
        email.requestFocus()
        dialog.setOnShowListener {
            styleButtons(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                authenticate(context, dialog, email, password, true, onAuthChanged)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                authenticate(context, dialog, email, password, false, onAuthChanged)
            }
            addAction(context, box, "RESET PASSWORD") {
                FirebaseAuthManager.sendPasswordReset(email.text.toString()) { ok, error ->
                    showResult(context, ok, error, "Password reset email sent")
                }
            }
            if (currentEmail != null) addAction(context, box, "SIGN OUT") {
                FirebaseAuthManager.signOutAndFallbackAnonymous { ok, error ->
                    showResult(context, ok, error, "Signed out")
                    if (ok) { dialog.dismiss(); onAuthChanged() }
                }
            }
        }
        dialog.show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }

    private fun field(context: Context, label: String, type: Int) = EditText(context).apply {
        hint = label
        inputType = type
        setTextColor(theme(context).text)
        setHintTextColor(theme(context).muted)
        background = GradientDrawable().apply {
            setColor(theme(context).field)
            setStroke(2, theme(context).accent)
            cornerRadius = 14f
        }
        setPadding(16, 12, 16, 12)
    }

    private fun addAction(context: Context, box: LinearLayout, label: String, action: () -> Unit) {
        box.addView(Button(context).apply {
            text = label
            setTextColor(theme(context).accent)
            setOnClickListener { action() }
        })
    }

    private fun styleButtons(dialog: AlertDialog) {
        listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE)
            .mapNotNull { dialog.getButton(it) }
            .forEach { it.setTextColor(theme(dialog.context).accent) }
    }

    private fun authenticate(context: Context, dialog: AlertDialog, email: EditText,
        password: EditText, signIn: Boolean, changed: () -> Unit) {
        val result: (Boolean, String?) -> Unit = { ok, error ->
            showResult(context, ok, error, if (signIn) "Signed in" else "Account created")
            if (ok) { dialog.dismiss(); changed() }
        }
        if (signIn) FirebaseAuthManager.signInWithEmail(email.text.toString(), password.text.toString(), result)
        else FirebaseAuthManager.registerWithEmail(email.text.toString(), password.text.toString(), result)
    }

    private fun showResult(context: Context, ok: Boolean, error: String?, success: String) {
        Toast.makeText(context, if (ok) success else "Authentication failed: ${error ?: "Unknown error"}", Toast.LENGTH_LONG).show()
    }
}