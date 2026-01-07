package com.scarlett.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.scarlett.app.R
import com.scarlett.app.ui.theme.Montserrat
import com.scarlett.app.data.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.*

// ---------- UI Constants ----------
private val AVATAR_SIZE = 50.dp
private val PLACEHOLDER_ICON = 30.dp
private val BRAND_RED = Color(0xFF8F0000)
private val PANEL_BG = Color(0xFF131313)
private val LIST_BG = Color(0xFF121212)
private val TAB_WIDTH = 168.dp
private val TAB_HEIGHT = 30.dp
private val TAB_CORNER = 22.dp

// ---------- ViewModel ----------
class ChatsViewModel : ViewModel() {
    private val firestore = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private val _contacts = MutableStateFlow<List<ChatPreview>>(emptyList())
    val contacts: StateFlow<List<ChatPreview>> = _contacts

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading

    private var listenerRegistration: ListenerRegistration? = null

    init {
        loadChatPreviews()
    }

    private fun loadChatPreviews() {
        val uid = auth.currentUser?.uid ?: return
        listenerRegistration = firestore.collection("chats")
            .whereArrayContains("participants", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    _loading.value = false
                    return@addSnapshotListener
                }

                val list = snapshot?.documents?.map { doc ->
                    val data = doc.data ?: emptyMap()
                    val lastMessage = data["lastMessage"] as? String
                    val lastMessageTime = data["lastMessageTime"] as? Long
                    val unreadCount = (data["unread_${uid}"] as? Long)?.toInt() ?: 0
                    val otherId = (data["participants"] as? List<*>)?.firstOrNull { it != uid } as? String

                    val basePreview = ChatPreview(
                        id = doc.id,
                        name = "Loading...",
                        email = "",
                        photoUrl = null,
                        lastMessage = lastMessage,
                        lastMessageTime = lastMessageTime,
                        unreadCount = unreadCount,
                        otherUserId = otherId
                    )

                    // Fetch other user’s profile for display
                    if (otherId != null) {
                        firestore.collection("users").document(otherId).get()
                            .addOnSuccessListener { userDoc ->
                                val userName = userDoc.getString("displayName") ?: "Unknown"
                                val userEmail = userDoc.getString("email") ?: ""
                                val userPhoto = userDoc.getString("photoUrl")

                                _contacts.value = _contacts.value.map {
                                    if (it.id == doc.id) it.copy(
                                        name = userName,
                                        email = userEmail,
                                        photoUrl = userPhoto
                                    ) else it
                                }
                            }
                    }

                    basePreview
                } ?: emptyList()

                _contacts.value = list
                _loading.value = false

                // ✅ Detect and apply unread increments
                snapshot?.documents?.forEach { doc ->
                    val data = doc.data ?: return@forEach
                    val pendingUnreadFor = data["pendingUnreadFor"] as? String
                    val chatRef = doc.reference
                    val currentUid = auth.currentUser?.uid

                    if (pendingUnreadFor == currentUid) {
                        chatRef.update(
                            mapOf(
                                "unread_${currentUid}" to FieldValue.increment(1),
                                "pendingUnreadFor" to FieldValue.delete()
                            )
                        )
                    }
                }
            }
    }

    override fun onCleared() {
        super.onCleared()
        listenerRegistration?.remove()
    }
}


data class ChatPreview(
    val id: String,
    val name: String,
    val email: String,
    val photoUrl: String?,
    val lastMessage: String?,
    val lastMessageTime: Long?,
    val unreadCount: Int,
    val otherUserId: String? = null
)

// ---------- Tabs ----------
private enum class HomeTab { Chats, Groups }

// ---------- HomeScreen ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(navController: NavHostController, viewModel: ChatsViewModel = viewModel()) {
    // ----- Required states -----
    val contacts by viewModel.contacts.collectAsState()
    val loading by viewModel.loading.collectAsState()
    var activeTab by remember { mutableStateOf(HomeTab.Chats) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // ----- Contact request logic -----
    val firestore = FirebaseFirestore.getInstance()
    val auth = FirebaseAuth.getInstance()
    val addContactViewModel: AddContactViewModel = viewModel()
    var pendingRequest by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Only check once when app opens
    LaunchedEffect(Unit) {
        val uid = auth.currentUser?.uid ?: return@LaunchedEffect
        firestore.collection("users").document(uid).collection("requests")
            .whereEqualTo("status", "pending")
            .get()
            .addOnSuccessListener { snapshot ->
                snapshot.documents.firstOrNull()?.let { doc ->
                    val fromId = doc.getString("fromId") ?: return@addOnSuccessListener
                    val fromName = doc.getString("fromName") ?: "Unknown"
                    pendingRequest = fromId to fromName
                }
            }
    }

    // Show popup if request exists
    pendingRequest?.let { (fromId, fromName) ->
        AlertDialog(
            onDismissRequest = { pendingRequest = null },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        addContactViewModel.acceptContactRequest(fromId)
                        firestore.collection("users").document(auth.currentUser!!.uid)
                            .collection("requests").document(fromId)
                            .delete().await()
                        pendingRequest = null
                        snackbar.showSnackbar("Contact added!")
                    }
                }) {
                    Text("Accept", color = BRAND_RED, fontFamily = Montserrat)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        firestore.collection("users").document(auth.currentUser!!.uid)
                            .collection("requests").document(fromId)
                            .delete().await()
                        pendingRequest = null
                    }
                }) {
                    Text("Decline", color = Color.Gray, fontFamily = Montserrat)
                }
            },
            title = {
                Text("New Contact Request", color = Color.White, fontFamily = Montserrat)
            },
            text = {
                Text("$fromName wants to add you as a contact", color = Color.White, fontFamily = Montserrat)
            },
            containerColor = Color(0xFF1A1A1A),
            shape = RoundedCornerShape(24.dp)
        )
    }

    // ----- UI -----
    Scaffold(
        containerColor = Color.White,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            var menuOpen by remember { mutableStateOf(false) }

            TopAppBar(
                title = {
                    Text(
                        "SCARLETT",
                        fontWeight = FontWeight.Normal,
                        fontFamily = Montserrat,
                        fontSize = 28.sp,
                        color = Color.Black
                    )
                },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Image(
                            painter = painterResource(R.drawable.ic_more_vert),
                            contentDescription = "Menu"
                        )
                    }

                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Add contact") },
                            onClick = {
                                menuOpen = false
                                navController.navigate("addContact")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Profile") },
                            onClick = {
                                menuOpen = false
                                navController.navigate("userProfile")
                            }
                        )
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false })
                        Divider()
                        DropdownMenuItem(
                            text = { Text("Sign out", color = Color.Red) },
                            onClick = {
                                menuOpen = false
                                val context = navController.context
                                val authInstance = FirebaseAuth.getInstance()
                                authInstance.signOut()

                                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                    .requestIdToken(context.getString(R.string.default_web_client_id))
                                    .requestEmail()
                                    .build()
                                val googleClient = GoogleSignIn.getClient(context, gso)
                                googleClient.signOut().addOnCompleteListener {
                                    navController.navigate("login") {
                                        popUpTo(0) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.White,
                    titleContentColor = Color.Black
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { navController.navigate("addContact") },
                containerColor = BRAND_RED,
                shape = RoundedCornerShape(22.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = "Add",
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp))
                    .background(PANEL_BG)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    PillTab("Chats", activeTab == HomeTab.Chats) { activeTab = HomeTab.Chats }
                    Spacer(Modifier.width(24.dp))
                    PillTab("Groups", activeTab == HomeTab.Groups) { activeTab = HomeTab.Groups }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LIST_BG)
            ) {
                when (activeTab) {
                    HomeTab.Chats -> {
                        if (loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = BRAND_RED)
                            }
                        } else if (contacts.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "No chats yet",
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontFamily = Montserrat
                                )
                            }
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(contacts, key = { it.id }) { chat ->
                                    ChatPreviewRow(chat = chat) {
                                        navController.navigate("chatThread/${chat.id}")
                                    }
                                }
                                item { Spacer(modifier = Modifier.height(72.dp)) }
                            }
                        }
                    }

                    HomeTab.Groups -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Groups feature coming soon",
                                color = Color.White.copy(alpha = 0.7f),
                                fontFamily = Montserrat
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------- PillTab ----------
@Composable
private fun PillTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val stroke = if (selected) Color.Transparent else Color(0xFF3A3A3A)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(TAB_CORNER),
        color = if (selected) BRAND_RED else Color.Transparent,
        border = if (selected) null else BorderStroke(1.dp, stroke)
    ) {
        Box(
            modifier = Modifier
                .width(TAB_WIDTH)
                .height(TAB_HEIGHT),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = Color.White.copy(alpha = if (selected) 1f else 0.85f),
                fontSize = 18.sp,
                fontFamily = Montserrat
            )
        }
    }
}

// ---------- ChatPreview Row ----------
@Composable
private fun ChatPreviewRow(chat: ChatPreview, onClick: () -> Unit) {
    val formattedTime = remember(chat.lastMessageTime) {
        if (chat.lastMessageTime == null) "" else {
            val cal = Calendar.getInstance()
            val msgCal = Calendar.getInstance().apply { timeInMillis = chat.lastMessageTime }
            when {
                msgCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                        msgCal.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR) ->
                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(chat.lastMessageTime))
                msgCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                        msgCal.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR) - 1 ->
                    "Yesterday"
                else ->
                    SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(chat.lastMessageTime))
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!chat.photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = chat.photoUrl,
                contentDescription = "Profile",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE0E0E0)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_avatar_placeholder),
                    contentDescription = "Avatar",
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chat.name,
                color = Color.White,
                fontFamily = Montserrat,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = chat.lastMessage ?: chat.email,
                color = Color(0xFFB8B8B8),
                fontFamily = Montserrat,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (formattedTime.isNotEmpty()) {
                Text(
                    text = formattedTime,
                    color = if (chat.unreadCount > 0) BRAND_RED else Color(0xFFB8B8B8),
                    fontFamily = Montserrat,
                    fontSize = 13.sp
                )
            }
            if (chat.unreadCount > 0) {
                val displayCount =
                    if (chat.unreadCount > 99) "99+" else chat.unreadCount.toString()
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(22.dp)
                        .background(BRAND_RED, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = displayCount,
                        color = Color.White,
                        fontFamily = Montserrat,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

