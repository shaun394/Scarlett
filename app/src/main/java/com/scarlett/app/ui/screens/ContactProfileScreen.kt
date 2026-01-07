package com.scarlett.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.scarlett.app.R
import com.scarlett.app.ui.theme.Montserrat
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Locale

private val BG_DARK = Color(0xFF111111)
private val BORDER_GRAY = Color(0xFF2E2E2E)
private val BRAND_RED = Color(0xFF8F0000)
private val TEXT_WHITE = Color.White

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactProfileScreen(
    navController: NavHostController,
    contactUid: String,
    contactName: String,
    contactEmail: String,
    contactPhoto: String
) {
    val db = FirebaseFirestore.getInstance()
    val auth = FirebaseAuth.getInstance()
    val user = auth.currentUser ?: return
    val uid = user.uid
    val scope = rememberCoroutineScope()

    var isBlocked by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    var joinedDate by remember { mutableStateOf<String?>(null) }

    BackHandler { navController.popBackStack() }

    LaunchedEffect(contactUid) {
        db.collection("users").document(uid)
            .collection("blocked").document(contactUid)
            .addSnapshotListener { snap, _ ->
                isBlocked = snap?.exists() == true
            }

        db.collection("users").document(contactUid).get()
            .addOnSuccessListener {
                val joined = it.getTimestamp("joinedAt") ?: Timestamp.now()
                joinedDate = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(joined.toDate())
            }
    }

    Scaffold(
        containerColor = BG_DARK,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Profile",
                        color = TEXT_WHITE,
                        fontFamily = Montserrat,
                        fontSize = 20.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "Back",
                            tint = TEXT_WHITE
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BG_DARK)
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = 28.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(32.dp))

            // --- Profile Photo ---
            if (contactPhoto != "null" && contactPhoto.isNotBlank()) {
                AsyncImage(
                    model = contactPhoto,
                    contentDescription = "Profile photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2E2E2E)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_avatar_placeholder),
                        contentDescription = "Avatar",
                        modifier = Modifier.size(48.dp)
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // --- Name and Email ---
            Text(
                text = contactName.replace("+", " "),
                color = TEXT_WHITE,
                fontFamily = Montserrat,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = contactEmail,
                color = Color(0xFFB8B8B8),
                fontFamily = Montserrat,
                fontSize = 14.sp
            )

            Spacer(Modifier.height(24.dp))

            // --- Call & Video (moved above joined section) ---
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallButton(R.drawable.ic_call, "Call")
                CallButton(R.drawable.ic_video_call, "Video")
            }

            Spacer(Modifier.height(40.dp))

            // --- Joined Section (moved below call row) ---
            Divider(color = BORDER_GRAY, thickness = 1.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp, horizontal = 8.dp)
            ) {
                Text(
                    text = "Joined",
                    color = Color.White,
                    fontFamily = Montserrat,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = joinedDate ?: "—",
                    color = Color(0xFFB8B8B8),
                    fontFamily = Montserrat,
                    fontSize = 14.sp
                )
            }
            Divider(color = BORDER_GRAY, thickness = 1.dp)

            Spacer(Modifier.height(20.dp))

// --- Block/Delete Section ---
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isBlocked) {
                    // ✅ Unblock (white)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val other = contactUid
                                db.collection("users").document(uid)
                                    .collection("blocked").document(other)
                                    .delete()
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_block),
                            contentDescription = "Unblock",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Unblock",
                            color = Color.White,
                            fontFamily = Montserrat,
                            fontSize = 16.sp
                        )
                    }
                } else {
                    // ✅ Block Contact (white)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val blockRef = db.collection("users").document(uid)
                                    .collection("blocked").document(contactUid)
                                scope.launch {
                                    val data = mapOf("blockedAt" to System.currentTimeMillis())
                                    blockRef.set(data, SetOptions.merge()).await()
                                }
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_block),
                            contentDescription = "Block Contact",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Block Contact",
                            color = Color.White,
                            fontFamily = Montserrat,
                            fontSize = 16.sp
                        )
                    }
                }

                // 🗑 Always show Delete Contact (red)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { askDelete = true }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = "Delete Contact",
                        tint = BRAND_RED,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Delete Contact",
                        color = BRAND_RED,
                        fontFamily = Montserrat,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }

    // --- Confirm Delete Dialog ---
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Delete Contact", color = Color.White, fontFamily = Montserrat) },
            text = {
                Text(
                    "Remove this contact and delete the chat history?",
                    color = Color.White.copy(alpha = 0.9f),
                    fontFamily = Montserrat
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        askDelete = false
                        scope.launch {
                            val chatRef = chatRefFor(db, uid, contactUid)
                            deleteContactAndChat(
                                myUid = uid,
                                otherUid = contactUid,
                                chatDocRef = chatRef,
                                navController = navController
                            )
                        }
                    }
                ) { Text("Delete", color = BRAND_RED, fontFamily = Montserrat) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) {
                    Text("Cancel", color = Color.Gray, fontFamily = Montserrat)
                }
            },
            containerColor = BG_DARK
        )
    }
}

@Composable
private fun CallButton(icon: Int, text: String) {
    Surface(
        onClick = { /* not connected yet */ },
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BORDER_GRAY),
        color = Color.Transparent,
        modifier = Modifier
            .width(120.dp)
            .height(72.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = text,
                tint = BRAND_RED,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text,
                color = Color.White,
                fontFamily = Montserrat,
                fontSize = 14.sp
            )
        }
    }
}
