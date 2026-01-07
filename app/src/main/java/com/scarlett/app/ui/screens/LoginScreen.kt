package com.scarlett.app.ui.screens

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore   // ⬅️ add
import com.scarlett.app.R
import com.scarlett.app.data.UserRepository
import com.scarlett.app.ui.theme.Montserrat
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(navController: NavController) {
    val context = LocalContext.current
    val auth = FirebaseAuth.getInstance()
    val db = remember { FirebaseFirestore.getInstance() }        // ⬅️ add
    var isOffline by remember { mutableStateOf(!isConnected(context)) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    // ⬅️ Helper: check Firestore + route
    fun routeBasedOnProfile(uid: String) {
        if (isOffline) {
            // Your rule: offline stays on Login with message
            message = "You’re offline. Connect to continue."
            return
        }
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                val complete = doc.getBoolean("profileComplete") == true
                if (complete) {
                    navController.navigate("home") {
                        popUpTo("login") { inclusive = true }
                        popUpTo("splash") { inclusive = true }
                    }
                } else {
                    navController.navigate("profileSetup") {
                        popUpTo("login") { inclusive = true }
                        popUpTo("splash") { inclusive = true }
                    }
                }
            }
            .addOnFailureListener {
                // If no doc yet or error → treat as first-time
                navController.navigate("profileSetup") {
                    popUpTo("login") { inclusive = true }
                    popUpTo("splash") { inclusive = true }
                }
            }
    }

    // If already signed in, decide where to go based on profileComplete
    LaunchedEffect(Unit) {
        auth.currentUser?.let { routeBasedOnProfile(it.uid) }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            val credential = GoogleAuthProvider.getCredential(account.idToken, null)
            auth.signInWithCredential(credential).addOnCompleteListener { signInTask ->
                if (signInTask.isSuccessful) {
                    auth.currentUser?.uid?.let {
                        scope.launch { UserRepository.createUserDocIfMissing() }

                        routeBasedOnProfile(it)
                    }
                } else {
                    message = "Sign-in failed. Please try again."
                }
            }
        } catch (e: Exception) {
            message = "Sign-in cancelled."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Spacer(modifier = Modifier.height(80.dp))

        Image(
            painter = painterResource(id = R.drawable.ic_logo),
            contentDescription = "Scarlett Logo",
            modifier = Modifier
                .size(200.dp)
                .padding(bottom = 12.dp)
        )

        Spacer(modifier = Modifier.height(150.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .background(
                    color = Color(0xFF9C0000),
                    shape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(40.dp))
                Text(
                    text = "Log in",
                    fontSize = 32.sp,
                    color = Color.White,
                    fontFamily = Montserrat
                )

                Spacer(modifier = Modifier.height(20.dp))

                if (isOffline) {
                    Text(
                        text = "You’re offline. Connect to the internet to continue.",
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                } else {
                    GoogleSignInButton {
                        message = ""
                        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                            .requestIdToken("815379471937-6i57jahed2ni36vo1usg8r3rjq9oatqm.apps.googleusercontent.com")
                            .requestEmail()
                            .build()
                        val signInClient = GoogleSignIn.getClient(context, gso)
                        launcher.launch(signInClient.signInIntent)
                    }
                }

                if (message.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(text = message, color = Color.White)
                }

                Spacer(modifier = Modifier.height(100.dp))
                Text(
                    text = "By continuing you agree to the Terms and Privacy Policy.",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun GoogleSignInButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.White),
        shape = RoundedCornerShape(50)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Image(painter = painterResource(id = R.drawable.ic_google_logo), contentDescription = "Google logo", modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Sign in with Google", color = Color.Black, fontSize = 15.sp)
        }
    }
}

// Network check
private fun isConnected(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val net = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(net) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
