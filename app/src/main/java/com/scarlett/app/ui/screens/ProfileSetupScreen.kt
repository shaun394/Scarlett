// ProfileSetupScreen.kt
package com.scarlett.app.ui.screens

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.scarlett.app.R
import com.scarlett.app.ui.theme.Montserrat

@Composable
fun ProfileSetupScreen(navController: NavController) {
    val auth = FirebaseAuth.getInstance()
    val user = auth.currentUser
    val db = remember { FirebaseFirestore.getInstance() }
    val context = androidx.compose.ui.platform.LocalContext.current

    var displayName by remember { mutableStateOf(user?.displayName.orEmpty()) }
    val email = user?.email.orEmpty()

    var pickedImageUri by remember { mutableStateOf<Uri?>(null) }
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> pickedImageUri = uri }

    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Spacer(Modifier.height(80.dp))

        // Top logo (no name text – it’s in the logo)
        Image(
            painter = painterResource(R.drawable.ic_logo),
            contentDescription = "Scarlett Logo",
            modifier = Modifier.size(200.dp)
        )

        Spacer(Modifier.height(24.dp))

        // Red rounded sheet
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .background(
                    color = Color(0xFF9C0000),
                    shape = RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding() // moves content up when keyboard opens
                    .verticalScroll(rememberScrollState()) // makes it scrollable
                    .padding(horizontal = 28.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Set up Profile",
                    color = Color.White,
                    fontSize = 32.sp,
                    fontFamily = Montserrat
                )

                Spacer(Modifier.height(20.dp))

                // Avatar: picked image > Google photo > grey circle with center icon
                val googlePhoto = user?.photoUrl
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE0E0E0))
                        .clickable { pickImage.launch("image/*") },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        pickedImageUri != null -> {
                            AsyncImage(
                                model = pickedImageUri,
                                contentDescription = "Avatar",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        googlePhoto != null -> {
                            AsyncImage(
                                model = googlePhoto,
                                contentDescription = "Google Avatar",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        else -> {
                            // grey circle with add-photo icon centered
                            Image(
                                painter = painterResource(R.drawable.ic_add_photo),
                                contentDescription = "Add photo",
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))

                // Name (editable)
                TextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    singleLine = true,
                    placeholder = { Text("Name") },
                    colors = textFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                // Email (read-only)
                TextField(
                    value = email,
                    onValueChange = {},
                    singleLine = true,
                    readOnly = true,
                    enabled = false,
                    placeholder = { Text("Email") },
                    colors = textFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = {
                        error = null
                        if (!isConnected(context)) {
                            error = "You’re offline. Connect to continue."
                            return@Button
                        }
                        val uid = user?.uid ?: run {
                            error = "Not signed in."
                            return@Button
                        }
                        if (displayName.isBlank()) {
                            error = "Please enter your name."
                            return@Button
                        }

                        saving = true
                        val photo = pickedImageUri?.toString() ?: user?.photoUrl?.toString()
                        val data = hashMapOf(
                            "displayName" to displayName.trim(),
                            "email" to email,
                            "photoUrl" to photo,
                            "joinedAt" to FieldValue.serverTimestamp(),
                            "profileComplete" to true
                        )

                        db.collection("users").document(uid)
                            .set(data, SetOptions.merge())
                            .addOnSuccessListener {
                                saving = false
                                navController.navigate("home") {
                                    popUpTo("splash") { inclusive = true }
                                }
                            }
                            .addOnFailureListener {
                                saving = false
                                error = "Could not save profile. Try again."
                            }
                    },
                    enabled = !saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Black)
                ) {
                    Text(if (saving) "Saving..." else "Save & Continue", color = Color.White)
                }

                Spacer(Modifier.height(16.dp))

//                Text(
//                    "You can add a photo later in Profile.",
//                    color = Color.White.copy(alpha = 0.8f),
//                    textAlign = TextAlign.Center
//                )

                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(error!!, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun textFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White,
    disabledContainerColor = Color.White,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    cursorColor = Color.Black,
    focusedTextColor = Color.Black,
    unfocusedTextColor = Color.Black,
    disabledTextColor = Color(0xFF666666),
    disabledLabelColor = Color(0xFF666666)
)

private fun isConnected(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val net = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(net) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
