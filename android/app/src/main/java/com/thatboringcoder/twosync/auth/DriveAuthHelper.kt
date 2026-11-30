package com.thatboringcoder.twosync.auth

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope

object DriveAuthHelper {
    const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive"

    fun getSignInClient(context: Context): GoogleSignInClient {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DRIVE_SCOPE))
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    fun getSignedInAccount(context: Context): GoogleSignInAccount? {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        return if (GoogleSignIn.hasPermissions(account, Scope(DRIVE_SCOPE))) {
            account
        } else {
            null
        }
    }

    fun getSignInIntent(context: Context): Intent =
        getSignInClient(context).signInIntent

    /**
     * Fetches a fresh OAuth2 access token for Google Drive API calls (must be called off the main thread).
     */
    fun fetchAccessToken(context: Context): String {
        val account = GoogleSignIn.getLastSignedInAccount(context)?.account
            ?: throw IllegalStateException("Not signed in with Google")
        return GoogleAuthUtil.getToken(context, account, "oauth2:$DRIVE_SCOPE")
    }
}
