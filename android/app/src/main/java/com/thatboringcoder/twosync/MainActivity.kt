package com.thatboringcoder.twosync

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.thatboringcoder.twosync.auth.DriveAuthHelper
import com.thatboringcoder.twosync.ui.MainScreen
import com.thatboringcoder.twosync.ui.MainViewModel
import com.thatboringcoder.twosync.ui.TwoSyncTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        setContent {
            TwoSyncTheme {
                val signInLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                    if (task.isSuccessful) {
                        viewModel.onSignInCompleted()
                    } else {
                        viewModel.refreshState()
                    }
                }

                MainScreen(
                    viewModel = viewModel,
                    onLaunchGoogleSignIn = {
                        signInLauncher.launch(DriveAuthHelper.getSignInIntent(this))
                    }
                )
            }
        }
    }
}
