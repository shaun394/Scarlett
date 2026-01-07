package com.scarlett.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.scarlett.app.R
import com.scarlett.app.data.UserRepository
import kotlinx.coroutines.launch

// Fonts and colors
private val Montserrat = FontFamily(
    Font(R.font.montserrat_regular),
    Font(R.font.montserrat_semibold, FontWeight.SemiBold),
    Font(R.font.montserrat_light, FontWeight.Light)
)

private val BRAND_RED = Color(0xFF8F0000)
private val BG_DARK = Color(0xFF121212)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(onBack: () -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }
    val user = auth.currentUser
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showEditDialog by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("Loading...") }

    // Load Firestore name
    LaunchedEffect(Unit) {
        name = UserRepository.getUserDisplayName()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Profile",
                        color = Color.White,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Image(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "Back",
                            modifier = Modifier
                                .size(24.dp)
                                .padding(2.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BG_DARK
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = BG_DARK
    ) { innerPadding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .background(BG_DARK),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            // Profile photo (Google account)
            AsyncImage(
                model = user?.photoUrl,
                contentDescription = "Profile photo",
                modifier = Modifier
                    .size(120.dp)
                    .clip(CircleShape)
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Name section
            Text(
                text = "Name",
                color = Color.Gray,
                fontFamily = Montserrat,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = name,
                color = Color.White,
                fontFamily = Montserrat,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditDialog = true }
                    .padding(vertical = 6.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Divider(color = Color.DarkGray, thickness = 1.dp, modifier = Modifier.padding(vertical = 8.dp))

            // Email section (click to copy)
            Text(
                text = "Email",
                color = Color.Gray,
                fontFamily = Montserrat,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = user?.email ?: "No email found",
                color = Color.White,
                fontFamily = Montserrat,
                fontSize = 16.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        copyToClipboard(context, user?.email ?: "")
                        scope.launch {
                            snackbarHostState.showSnackbar("Email copied")
                        }
                    }
                    .padding(vertical = 6.dp)
            )

            Divider(color = Color.DarkGray, thickness = 1.dp, modifier = Modifier.padding(vertical = 8.dp))

        }
    }

    // Edit name dialog
    if (showEditDialog) {
        EditNameDialog(
            currentName = name,
            onDismiss = { showEditDialog = false },
            onSave = { newName ->
                scope.launch {
                    UserRepository.updateUserDisplayName(newName)
                    name = newName
                    snackbarHostState.showSnackbar("Name updated")
                }
                showEditDialog = false
            }
        )
    }
}

@Composable
private fun EditNameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var newName by remember { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Edit Name",
                fontFamily = Montserrat,
                fontWeight = FontWeight.SemiBold,
                color = Color.White // <-- Title text white
            )
        },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = Montserrat,
                    color = Color.White // <-- Input text white
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BRAND_RED,
                    unfocusedBorderColor = Color.Gray,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(newName.trim()) }) {
                Text("Save", color = BRAND_RED, fontFamily = Montserrat)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", fontFamily = Montserrat, color = Color.Gray)
            }
        },
        containerColor = BG_DARK
    )
}


private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("email", text))
}
