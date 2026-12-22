package com.ejemplo.laptimer.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.EmailAuthProvider
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** Handles prior anonymous Firebase Auth and token retrieval for REST calls. */
object FirebaseAuthManager {

    fun currentUid(): String? = FirebaseAuth.getInstance().currentUser?.uid
    fun currentEmail(): String? = FirebaseAuth.getInstance().currentUser?.email
    fun isAnonymous(): Boolean = FirebaseAuth.getInstance().currentUser?.isAnonymous == true

    fun signInWithEmail(email: String, pass: String, onResult: (Boolean, String?) -> Unit) {
        FirebaseAuth.getInstance().signInWithEmailAndPassword(email.trim(), pass)
            .addOnCompleteListener { onResult(it.isSuccessful, it.exception?.localizedMessage) }
    }

    fun registerWithEmail(email: String, pass: String, onResult: (Boolean, String?) -> Unit) {
        val auth = FirebaseAuth.getInstance()
        val current = auth.currentUser
        if (current?.isAnonymous == true) {
            current.linkWithCredential(EmailAuthProvider.getCredential(email.trim(), pass))
                .addOnCompleteListener { linked ->
                    if (linked.isSuccessful) onResult(true, null)
                    else auth.createUserWithEmailAndPassword(email.trim(), pass)
                        .addOnCompleteListener { created -> onResult(created.isSuccessful, created.exception?.localizedMessage) }
                }
        } else auth.createUserWithEmailAndPassword(email.trim(), pass)
            .addOnCompleteListener { onResult(it.isSuccessful, it.exception?.localizedMessage) }
    }

    fun sendPasswordReset(email: String, onResult: (Boolean, String?) -> Unit) {
        FirebaseAuth.getInstance().sendPasswordResetEmail(email.trim())
            .addOnCompleteListener { onResult(it.isSuccessful, it.exception?.localizedMessage) }
    }

    fun signOutAndFallbackAnonymous(onResult: (Boolean, String?) -> Unit) {
        val auth = FirebaseAuth.getInstance()
        auth.signOut()
        cachedToken = null
        cachedTokenExpiryMs = 0L
        auth.signInAnonymously().addOnCompleteListener { onResult(it.isSuccessful, it.exception?.localizedMessage) }
    }

    private const val TAG = "FirebaseAuthManager"
    private val mutex = Mutex()

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedTokenExpiryMs: Long = 0L

    suspend fun ensureAuthenticated(): String {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser
        if (user != null) {
            return user.uid
        }
        return mutex.withLock {
            val userCheck = auth.currentUser
            if (userCheck != null) {
                userCheck.uid
            } else {
                Log.i(TAG, "No active user found. Executing signInAnonymously()...")
                val result = auth.signInAnonymously().await()
                val uid = result.user?.uid ?: throw IllegalStateException("Firebase Anonymous Auth failed")
                Log.i(TAG, "signInAnonymously() SUCCESS -> UID: $uid")
                uid
            }
        }
    }

    suspend fun getIdToken(forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        val currentCached = cachedToken
        if (!forceRefresh && currentCached != null && now < cachedTokenExpiryMs) {
            return currentCached
        }

        return mutex.withLock {
            val reCheckNow = System.currentTimeMillis()
            val reCheckToken = cachedToken
            if (!forceRefresh && reCheckToken != null && reCheckNow < cachedTokenExpiryMs) {
                return@withLock reCheckToken
            }

            val auth = FirebaseAuth.getInstance()
            val user = auth.currentUser ?: run {
                try {
                    ensureAuthenticated()
                    auth.currentUser
                } catch (e: Exception) {
                    Log.e(TAG, "ensureAuthenticated failed in getIdToken: ${e.message}")
                    null
                }
            } ?: return@withLock cachedToken

            try {
                val token = user.getIdToken(forceRefresh).await().token
                if (!token.isNullOrBlank()) {
                    cachedToken = token
                    cachedTokenExpiryMs = System.currentTimeMillis() + (50 * 60 * 1000L)
                    Log.d(TAG, "getIdToken(forceRefresh=$forceRefresh) SUCCESS for UID: ${user.uid}")
                }
                token ?: cachedToken
            } catch (e: Exception) {
                Log.w(TAG, "getIdToken() FAILED (${e.message}). Returning cached token fallback.")
                cachedToken
            }
        }
    }
}
