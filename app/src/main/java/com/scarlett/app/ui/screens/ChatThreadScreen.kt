package com.scarlett.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.scarlett.app.R
import com.scarlett.app.ui.theme.Montserrat
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

// ----- UI constants -----
private val CHAT_BUBBLE_CORNER = 20.dp
private val MESSAGE_TEXT_SIZE = 15.sp
private val TIME_TEXT_SIZE = 11.sp
private val AVATAR_SIZE = 40.dp
private val HEADER_TEXT_SIZE = 18.sp
private val COMPOSER_HEIGHT = 48.dp
private val DARK_BAR_HEIGHT = 48.dp

private val BG_LIGHT = Color(0xFFB3B3B3)
private val BG_DARK = Color(0xFF111111)
private val MSG_RED = Color(0xFF8F0000)
private val MSG_GRAY = Color(0xFF2E2E2E)
private val TEXT_WHITE = Color.White
private val TIME_GRAY = Color(0xFFCCCCCC)

// ----- Models -----
data class Message(
    val id: String = "",
    val text: String? = null,
    val imageUrl: String? = null,
    val senderId: String = "me",
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = "sent",          // sent | delivered | seen
    val isDeleted: Boolean = false,
    val hiddenFor: List<String> = emptyList()
)

data class ContactInfo(
    val name: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    val uid: String? = null
)

// =====================================================
// Chat Thread Screen
// =====================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(navController: NavHostController, chatId: String) {
    val firestore = FirebaseFirestore.getInstance()
    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser
    val uid = currentUser?.uid ?: return

    val chatDocRef = remember(chatId) { firestore.collection("chats").document(chatId) }

    val messages = remember { mutableStateListOf<Message>() }
    var contact by remember { mutableStateOf(ContactInfo()) }
    var loadingContact by remember { mutableStateOf(true) }
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }


    // image preview
    var previewImageUrl by remember { mutableStateOf<String?>(null) }

    // ---- block state (my block list lives under /users/{uid}/blocked/{otherUid})
    var isBlocked by remember { mutableStateOf(false) }

    // confirm delete dialog
    var askDelete by remember { mutableStateOf(false) }

    // ----- Resolve other user + ensure minimal chat doc fields exist -----
    LaunchedEffect(chatId) {
        chatDocRef.get().addOnSuccessListener { chatDoc ->
            val (userA, userB) = chatDoc.getString("userA") to chatDoc.getString("userB")

            // if userA/userB not stored, infer from chatId "uid1_uid2"
            val (resolvedA, resolvedB) = if (userA.isNullOrBlank() || userB.isNullOrBlank()) {
                val parts = chatId.split("_")
                if (parts.size == 2) parts[0] to parts[1] else uid to uid
            } else userA!! to userB!!

            val otherUid = if (uid == resolvedA) resolvedB else resolvedA

            // make sure the fields I depend on exist
            val patch = hashMapOf<String, Any>(
                "userA" to resolvedA,
                "userB" to resolvedB,
                "participants" to FieldValue.arrayUnion(resolvedA, resolvedB)
            )
            patch["unread_$resolvedA"] = chatDoc.getLong("unread_$resolvedA") ?: 0L
            patch["unread_$resolvedB"] = chatDoc.getLong("unread_$resolvedB") ?: 0L
            chatDocRef.set(patch, SetOptions.merge())

            // pull the other user's profile for header
            firestore.collection("users").document(otherUid)
                .get()
                .addOnSuccessListener { u ->
                    contact = ContactInfo(
                        name = u.getString("displayName") ?: "Unknown",
                        email = u.getString("email") ?: "",
                        photoUrl = u.getString("photoUrl"),
                        uid = otherUid
                    )
                    loadingContact = false
                }
                .addOnFailureListener { loadingContact = false }

            // when I open the chat, my unread goes to 0
            chatDocRef.update("unread_$uid", 0L)

            // start watching my block doc so UI updates live
            firestore.collection("users").document(uid)
                .collection("blocked").document(otherUid)
                .addSnapshotListener { snap, _ ->
                    isBlocked = snap?.exists() == true
                }
        }.addOnFailureListener { loadingContact = false }
    }

    // ----- Real-time messages listener -----
    DisposableEffect(chatId) {
        val registration = chatDocRef
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener

                val list = snapshot?.documents?.mapNotNull { doc ->
                    val text = doc.getString("text")
                    val imageUrl = doc.getString("imageUrl")
                    val senderId = doc.getString("senderId") ?: ""
                    val timestamp = doc.getLong("timestamp") ?: 0L
                    val status = doc.getString("status") ?: "sent"
                    val deleted = doc.getBoolean("isDeleted") ?: false
                    val hiddenFor = (doc.get("hiddenFor") as? List<*>)?.filterIsInstance<String>() ?: emptyList()

                    // Mark as seen while viewing chat
                    if (senderId != uid && status != "seen") {
                        doc.reference.update("status", "seen")
                    }

                    Message(
                        id = doc.id,
                        text = text,
                        imageUrl = imageUrl,
                        senderId = senderId,
                        timestamp = timestamp,
                        status = status,
                        isDeleted = deleted,
                        hiddenFor = hiddenFor
                    )
                } ?: emptyList()

                messages.clear()
                messages.addAll(list)

                // ✅ Ensure unread badge never appears after viewing
                if (list.isNotEmpty()) {
                    val latestFromOther = list.last().senderId != uid
                    if (latestFromOther) {
                        chatDocRef.update(
                            mapOf(
                                "unread_$uid" to 0L,
                                "pendingUnreadFor" to FieldValue.delete()
                            )
                        )
                    } else {
                        chatDocRef.update("unread_$uid", 0L)
                    }
                }

                // ✅ Smooth auto-scroll after small delay for layout stability
                if (messages.isNotEmpty()) {
                    coroutineScope.launch {
                        kotlinx.coroutines.delay(1000)
                        listState.animateScrollToItem(messages.lastIndex)
                    }
                }
            }

        onDispose {
            // ✅ When leaving chat, stop typing + clear unread state
            chatDocRef.update(
                mapOf(
                    "typingUserId" to null,
                    "unread_$uid" to 0L,
                    "pendingUnreadFor" to FieldValue.delete()
                )
            )
            registration.remove()
        }
    }


    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            kotlinx.coroutines.delay(1000) // same delay here for first open
            listState.scrollToItem(messages.lastIndex)
        }
    }


// ✅ Extra safety: ensure we start scrolled to bottom when screen opens
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }


    // mark delivered -> seen for any old delivered
    LaunchedEffect(chatId) {
        chatDocRef.collection("messages")
            .whereNotEqualTo("senderId", uid)
            .whereEqualTo("status", "delivered")
            .get()
            .addOnSuccessListener { snap ->
                snap.documents.forEach { it.reference.update("status", "seen") }
            }
        chatDocRef.update("unread_$uid", 0L)
    }

    // auto-scroll if I'm near bottom
    val shouldAutoScroll by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            lastVisible == messages.lastIndex || messages.size <= 3
        }
    }
    LaunchedEffect(messages) {
        if (messages.isNotEmpty() && shouldAutoScroll) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    BackHandler { navController.popBackStack() }

    // keyboard insets
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val imeVisible = imeBottomPx > 0

    LaunchedEffect(imeVisible, messages.size) {
        if (messages.isNotEmpty()) {
            // slight delay so layout measures keyboard height correctly
            kotlinx.coroutines.delay(250)
            if (imeVisible) {
                // scroll exactly to the last message, with a tiny offset fix
                listState.animateScrollToItem(messages.lastIndex, scrollOffset = -40)
            } else {
                // when keyboard closes, make sure last message still visible
                listState.animateScrollToItem(messages.lastIndex)
            }
        }
    }

    val imeBottom = with(density) { imeBottomPx.toDp() }

    val composerBottomPadding = if (imeVisible) 8.dp else DARK_BAR_HEIGHT + 8.dp
    val listBottomPadding = COMPOSER_HEIGHT + 16.dp +
            if (imeVisible) 0.dp else DARK_BAR_HEIGHT

    Scaffold(
        containerColor = BG_LIGHT,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = { ChatTopBar(navController, contact, loadingContact, chatDocRef, uid) }
    ) { inner ->
        Box(
            modifier = Modifier
                .padding(top = inner.calculateTopPadding())
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.ime)
                .background(BG_LIGHT)
        ) {
            if (messages.isEmpty()) {
                Text(
                    "Say hi 👋",
                    color = Color(0x88000000),
                    fontFamily = Montserrat,
                    fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // group by date
            val grouped = messages.groupBy {
                val cal = Calendar.getInstance().apply { timeInMillis = it.timestamp }
                "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize(), // ← removed imePadding()
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(
                    start = 10.dp,
                    end = 10.dp,
                    top = 10.dp,
                    bottom = listBottomPadding + 6.dp // ← single source of truth for bottom space
                )
            ) {
                grouped.forEach { (_, group) ->
                    val date = group.firstOrNull()?.timestamp ?: 0L
                    item {
                        val label = formatDateLabel(date)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF2E2E2E))
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    label,
                                    color = Color.White,
                                    fontFamily = Montserrat,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    items(group, key = { it.id }) { msg ->
                        if (!msg.hiddenFor.contains(uid)) {
                            ChatBubble(
                                message = msg,
                                currentUserId = uid,
                                chatDocRef = chatDocRef,
                                onImageClick = { previewImageUrl = it }
                            )
                        }
                    }
                }
            }


            // if I'm blocked (by myself), I hide the composer and show the banner row instead
            if (isBlocked) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(BG_DARK)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp), // ensures both buttons are equal height
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 🗑 Delete Contact button
                        Button(
                            onClick = { askDelete = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent
                            ),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.dp, Color.Transparent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = "Delete Contact",
                                    tint = Color(0xFF8F0000),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Delete Contact",
                                    color = Color(0xFF8F0000),
                                    fontFamily = Montserrat,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        // 🚫 Unblock button
                        Button(
                            onClick = {
                                val other = contact.uid ?: return@Button
                                firestore.collection("users").document(uid)
                                    .collection("blocked").document(other)
                                    .delete()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent
                            ),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.dp, Color.Transparent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_block),
                                    contentDescription = "Unblock",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Unblock",
                                    color = Color.White,
                                    fontFamily = Montserrat,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }
            } else {
                // --- Normal composer (unchanged) ---
                FloatingComposer(
                    chatDocRef = chatDocRef,
                    otherUid = contact.uid,
                    uid = uid,
                    input = input,
                    bottomPadding = composerBottomPadding,
                    onInputChange = { input = it },
                    onSend = {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            sendTextMessage(
                                chatDocRef = chatDocRef,
                                text = text,
                                senderUid = uid,
                                receiverUid = contact.uid
                            )
                            input = ""
                            coroutineScope.launch {
                                if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
                            }
                        }
                    }
                )
            }

            // full-screen image preview
            if (previewImageUrl != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.95f))
                        .clickable { previewImageUrl = null },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = previewImageUrl,
                        contentDescription = "Full image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    )
                }
                BackHandler { previewImageUrl = null }
            }

            // bottom dark bar
            if (!imeVisible) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(DARK_BAR_HEIGHT)
                        .background(BG_DARK)
                )
            }
        }
    }

    // delete contact confirm dialog (same style as the rest of my dialogs)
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
                        val other = contact.uid ?: return@TextButton
                        // run the destructive work
                        val scope = coroutineScope
                        scope.launch {
                            deleteContactAndChat(
                                myUid = uid,
                                otherUid = other,
                                chatDocRef = chatDocRef,
                                navController = navController
                            )
                            snackbarHostState.showSnackbar("Contact deleted")
                        }
                    }
                ) { Text("Delete", color = Color(0xFFB00020), fontFamily = Montserrat) }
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

// =====================================================
// UI parts
// =====================================================
@Composable
private fun ChatBubble(
    message: Message,
    currentUserId: String,
    chatDocRef: com.google.firebase.firestore.DocumentReference,
    onImageClick: (String) -> Unit
) {
    val isMe = message.senderId == currentUserId
    val bubbleColor = if (isMe) MSG_RED else MSG_GRAY
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))
    val clipboard = LocalClipboardManager.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier
                .wrapContentWidth()
                .clip(
                    RoundedCornerShape(
                        topStart = if (isMe) CHAT_BUBBLE_CORNER else 0.dp,
                        topEnd = if (isMe) 0.dp else CHAT_BUBBLE_CORNER,
                        bottomStart = CHAT_BUBBLE_CORNER,
                        bottomEnd = CHAT_BUBBLE_CORNER
                    )
                )
                .background(bubbleColor)
                .combinedClickable(
                    onClick = {},
                    onLongClick = { menuExpanded = true }
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column {
                when {
                    message.isDeleted -> Text(
                        "Message deleted",
                        color = TIME_GRAY,
                        fontStyle = FontStyle.Italic,
                        fontSize = MESSAGE_TEXT_SIZE,
                        fontFamily = Montserrat
                    )

                    !message.imageUrl.isNullOrEmpty() -> AsyncImage(
                        model = message.imageUrl,
                        contentDescription = "Sent image",
                        modifier = Modifier
                            .sizeIn(maxWidth = 250.dp, maxHeight = 300.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onImageClick(message.imageUrl!!) },
                        contentScale = ContentScale.Crop
                    )

                    !message.text.isNullOrBlank() -> Text(
                        message.text,
                        color = TEXT_WHITE,
                        fontSize = MESSAGE_TEXT_SIZE,
                        fontFamily = Montserrat
                    )
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(time, color = TIME_GRAY, fontSize = TIME_TEXT_SIZE, fontFamily = Montserrat)
                    if (isMe && !message.isDeleted) {
                        val statusText = when (message.status) {
                            "sent" -> "✓"
                            "delivered" -> "✓✓"
                            "seen" -> "✓✓"
                            else -> ""
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            statusText,
                            color = if (message.status == "seen") Color(0xFF4FC3F7) else TIME_GRAY,
                            fontSize = TIME_TEXT_SIZE,
                            fontFamily = Montserrat
                        )
                    }
                }
            }

            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                if (!message.isDeleted && !message.text.isNullOrBlank()) {
                    DropdownMenuItem(
                        text = { Text("Copy") },
                        onClick = {
                            clipboard.setText(AnnotatedString(message.text!!))
                            menuExpanded = false
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Delete for me") },
                    onClick = {
                        chatDocRef.collection("messages").document(message.id)
                            .update("hiddenFor", FieldValue.arrayUnion(currentUserId))
                        menuExpanded = false
                    }
                )
                if (isMe && !message.isDeleted) {
                    DropdownMenuItem(
                        text = { Text("Delete for everyone") },
                        onClick = {
                            chatDocRef.collection("messages").document(message.id).update(
                                mapOf(
                                    "isDeleted" to true,
                                    "text" to null
                                )
                            )
                            menuExpanded = false
                        }
                    )
                }
            }
        }
    }
}

// ----- Top bar + typing indicator -----
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTopBar(
    navController: NavHostController,
    contact: ContactInfo,
    loading: Boolean,
    chatDocRef: com.google.firebase.firestore.DocumentReference,
    uid: String
) {
    var isTyping by remember { mutableStateOf(false) }

    LaunchedEffect(contact.uid) {
        chatDocRef.addSnapshotListener { snapshot, _ ->
            val typingUser = snapshot?.getString("typingUserId")
            isTyping = typingUser != null && typingUser != uid
        }
    }

    Column {
        Spacer(
            Modifier
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .fillMaxWidth()
                .background(BG_DARK)
        )
        if (loading) {
            TopAppBar(
                title = {
                    Text(
                        "Loading...",
                        color = TEXT_WHITE,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.offset(y = 8.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BG_DARK),
                windowInsets = WindowInsets(0),
                modifier = Modifier.height(56.dp)
            )
        } else {
            ChatHeader(navController, contact, isTyping)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatHeader(
    navController: NavHostController,
    contact: ContactInfo,
    isTyping: Boolean
) {
    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = 6.dp)
                    .clickable {
                        // make sure I route safely (encode name/email/photo)
                        val encodedName = URLEncoder.encode(contact.name, StandardCharsets.UTF_8.toString())
                        val encodedEmail = URLEncoder.encode(contact.email, StandardCharsets.UTF_8.toString())
                        val encodedPhoto = URLEncoder.encode(contact.photoUrl ?: "null", StandardCharsets.UTF_8.toString())

                        navController.navigate("contactProfile/${contact.uid}/$encodedName/$encodedEmail/$encodedPhoto")
                    }
            ) {
                if (!contact.photoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = contact.photoUrl,
                        contentDescription = "Profile picture",
                        modifier = Modifier
                            .size(AVATAR_SIZE)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(AVATAR_SIZE)
                            .clip(CircleShape)
                            .background(Color(0xFFE0E0E0)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_avatar_placeholder),
                            contentDescription = "Avatar",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .align(Alignment.CenterVertically)
                ) {
                    Text(
                        text = contact.name.ifBlank { "Unknown" }.replace("+", " "),
                        color = TEXT_WHITE,
                        fontFamily = Montserrat,
                        fontSize = HEADER_TEXT_SIZE,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (isTyping) {
                        Text(
                            text = "Typing...",
                            color = Color(0xFFFF6B6B),
                            fontFamily = Montserrat,
                            fontSize = 12.sp,
                            fontStyle = FontStyle.Italic,
                            modifier = Modifier.graphicsLayer(translationY = -24f)
                        )
                    }
                }
            }
        },
        navigationIcon = {
            IconButton(
                onClick = { navController.popBackStack() },
                modifier = Modifier
                    .size(48.dp)
                    .offset(y = 2.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "Back",
                    tint = TEXT_WHITE
                )
            }
        },
        actions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .padding(end = 2.dp)
                    .offset(y = 6.dp)
            ) {
                IconButton(onClick = { /* call later */ }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_call),
                        contentDescription = "Call",
                        tint = TEXT_WHITE
                    )
                }
                IconButton(onClick = { /* video later */ }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_video_call),
                        contentDescription = "Video",
                        tint = TEXT_WHITE
                    )
                }
                IconButton(onClick = { /* menu later */ }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = "Menu",
                        tint = TEXT_WHITE
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = BG_DARK),
        windowInsets = WindowInsets(0),
        modifier = Modifier.height(56.dp)
    )
}

// ----- Composer -----
@Composable
private fun BoxScope.FloatingComposer(
    chatDocRef: com.google.firebase.firestore.DocumentReference,
    otherUid: String?,
    uid: String,
    input: String,
    bottomPadding: Dp,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit
) {
    val context = LocalContext.current
    val storage = FirebaseStorage.getInstance()
    var isUploading by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableStateOf(0f) }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val sizeBytes = context.contentResolver.openFileDescriptor(uri, "r")?.statSize ?: 0
        val MAX = 10 * 1024 * 1024 // 10MB
        if (sizeBytes > MAX) {
            Toast.makeText(context, "File too large (max 10 MB)", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }

        val chatId = chatDocRef.id
        val ref = storage.reference.child("chats/$chatId/${UUID.randomUUID()}.jpg")
        isUploading = true
        uploadProgress = 0f

        ref.putFile(uri)
            .addOnProgressListener { t ->
                uploadProgress = t.bytesTransferred.toFloat() / t.totalByteCount.toFloat()
            }
            .addOnSuccessListener {
                ref.downloadUrl.addOnSuccessListener { url ->
                    chatDocRef.collection("messages").add(
                        mapOf(
                            "imageUrl" to url.toString(),
                            "senderId" to uid,
                            "timestamp" to System.currentTimeMillis(),
                            "status" to "sent",
                            "isDeleted" to false,
                            "hiddenFor" to emptyList<String>()
                        )
                    )
                    updateChatPreview(
                        chatDocRef = chatDocRef,
                        lastMessage = "photo",
                        senderUid = uid,
                        receiverUid = otherUid
                    )
                }
                isUploading = false
                uploadProgress = 0f
            }
            .addOnFailureListener {
                Toast.makeText(context, "Upload failed", Toast.LENGTH_SHORT).show()
                isUploading = false
                uploadProgress = 0f
            }
    }

    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(BG_LIGHT)
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = bottomPadding)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            // input container
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF2E2E2E)),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = input,
                    onValueChange = {
                        onInputChange(it)
                        // push typing indicator
                        chatDocRef.update("typingUserId", if (it.isNotEmpty()) uid else null)
                    },
                    singleLine = true,
                    cursorBrush = SolidColor(Color.White),
                    textStyle = LocalTextStyle.current.copy(
                        color = Color.White,
                        fontSize = 15.sp,
                        lineHeight = 18.sp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 46.dp, top = 10.dp, bottom = 10.dp)
                )
                if (input.isEmpty()) {
                    Text(
                        "Message",
                        color = Color.Gray,
                        fontFamily = Montserrat,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(start = 16.dp)
                    )
                }
                IconButton(
                    onClick = { if (!isUploading) pickImageLauncher.launch("image/*") },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(44.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_attach_file),
                        contentDescription = "Attach",
                        tint = Color.White
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MSG_RED),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isUploading -> {
                        CircularProgressIndicator(
                            progress = uploadProgress,
                            color = Color.White,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    input.isNotBlank() -> {
                        IconButton(onClick = {
                            onSend()
                            chatDocRef.update("typingUserId", null)
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_send),
                                contentDescription = "Send",
                                tint = Color.White
                            )
                        }
                    }

                    else -> {
                        IconButton(onClick = { /* voice later */ }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_mic),
                                contentDescription = "Voice",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---- The banner I show when I've blocked this contact
@Composable
private fun BoxScope.BlockedBanner(
    onUnblock: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(BG_DARK)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            "You blocked this contact. Tap to unblock.",
            color = Color.White,
            fontFamily = Montserrat,
            fontSize = 13.sp,
            modifier = Modifier
                .weight(1f)
                .clickable { onUnblock() }
                .padding(end = 12.dp)
        )
        TextButton(onClick = onDelete) {
            Text("Delete Contact", color = Color(0xFFB00020), fontFamily = Montserrat)
        }
    }
}

// =====================================================
// Helpers
// =====================================================
private fun updateChatPreview(
    chatDocRef: com.google.firebase.firestore.DocumentReference,
    lastMessage: String,
    senderUid: String,
    receiverUid: String?
) {
    val now = System.currentTimeMillis()
    val previewText = if (lastMessage.equals("photo", true)) "photo" else lastMessage

    val updates = hashMapOf<String, Any>(
        "lastMessage" to previewText,
        "lastMessageTime" to now,
        "participants" to FieldValue.arrayUnion(senderUid, receiverUid ?: "")
    )

    // I don't increment unread here. I only mark who should get the unread count.
    if (!receiverUid.isNullOrBlank()) {
        updates["pendingUnreadFor"] = receiverUid
    }

    chatDocRef.set(updates, SetOptions.merge())
}

private fun sendTextMessage(
    chatDocRef: com.google.firebase.firestore.DocumentReference,
    text: String,
    senderUid: String,
    receiverUid: String?
) {
    val now = System.currentTimeMillis()
    val message = mapOf(
        "text" to text,
        "senderId" to senderUid,
        "timestamp" to now,
        "status" to "sent",
        "isDeleted" to false,
        "hiddenFor" to emptyList<String>()
    )

    chatDocRef.collection("messages").add(message)
        .addOnSuccessListener {
            val updates = hashMapOf<String, Any>(
                "lastMessage" to text,
                "lastMessageTime" to now
            )

            if (!receiverUid.isNullOrBlank()) {
                updates["pendingUnreadFor"] = receiverUid
            }

            chatDocRef.set(updates, SetOptions.merge())
        }
}

private fun formatDateLabel(timestamp: Long): String {
    val messageDate = Calendar.getInstance().apply { timeInMillis = timestamp }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

    return when {
        messageDate.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                messageDate.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) -> "Today"

        messageDate.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
                messageDate.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR) -> "Yesterday"

        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(timestamp))
    }
}
