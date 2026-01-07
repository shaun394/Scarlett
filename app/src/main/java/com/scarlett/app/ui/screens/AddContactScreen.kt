package com.scarlett.app.ui.screens

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.scarlett.app.R
import com.scarlett.app.data.Contact
import com.scarlett.app.ui.theme.Montserrat
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// ---------------------------
// Colors and constants
// ---------------------------
private val BG_DARK = Color(0xFF111111)
private val TEXT_PRIMARY = Color(0xFFEDEDED)
private val FIELD_CONTAINER = Color(0xFFFFFFFF)
private val FIELD_PLACEHOLDER = Color(0xFF8E8E8E)
private val BRAND_RED = Color(0xFF8F0000)
private val DIVIDER = Color(0xFF000000)

// ---------------------------
// Repository
// ---------------------------
interface ContactRepository {
    suspend fun addContactIfNotExists(contact: Contact): Boolean
}

class FirebaseContactRepository : ContactRepository {
    private val firestore = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    override suspend fun addContactIfNotExists(contact: Contact): Boolean {
        val uid = auth.currentUser?.uid ?: error("User not signed in")
        val contactsRef = firestore.collection("users")
            .document(uid)
            .collection("contacts")

        val existing = contactsRef.whereEqualTo("email", contact.email).get().await()
        if (!existing.isEmpty) return false

        contactsRef.document(contact.id).set(contact, SetOptions.merge()).await()
        return true
    }
}

// ---------------------------
// UI State + ViewModel
// ---------------------------
data class AddContactUiState(
    val name: String = "",
    val email: String = "",
    val nameError: String? = null,
    val emailError: String? = null,
    val isSaving: Boolean = false
) {
    val canSave: Boolean
        get() = !isSaving && name.isNotBlank() && email.isNotBlank() &&
                nameError == null && emailError == null
}

class AddContactViewModel(
    private val repository: ContactRepository = FirebaseContactRepository()
) : ViewModel() {

    private val firestore = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    var uiState by mutableStateOf(AddContactUiState())
        private set

    fun onNameChange(value: String) {
        uiState = uiState.copy(name = value, nameError = null)
    }

    fun onEmailChange(value: String) {
        uiState = uiState.copy(email = value, emailError = null)
    }

    private fun getGoogleProfilePhoto(email: String): String? {
        return if (email.endsWith("@gmail.com", true) || email.endsWith("@googlemail.com", true)) {
            "https://lh3.googleusercontent.com/a-/AOh14G${email.hashCode()}"
        } else null
    }

    /**
     * Send a contact request to the other user.
     */
    suspend fun saveContact(): Pair<Boolean, String?> {
        val nameErr = if (uiState.name.isBlank()) "Name is required" else null
        val emailErr = when {
            uiState.email.isBlank() -> "Email is required"
            !Patterns.EMAIL_ADDRESS.matcher(uiState.email).matches() -> "Enter a valid email"
            else -> null
        }
        uiState = uiState.copy(nameError = nameErr, emailError = emailErr)
        if (nameErr != null || emailErr != null) return false to "Please fix the errors"

        uiState = uiState.copy(isSaving = true)
        val email = uiState.email.trim().lowercase()
        val currentUser = auth.currentUser ?: return false to "User not signed in"

        return try {
            // --- Check if target user exists ---
            val query = firestore.collection("users")
                .whereEqualTo("email", email)
                .get()
                .await()
            if (query.isEmpty) {
                uiState = uiState.copy(isSaving = false)
                return false to "Email not registered in system"
            }

            val contactDoc = query.documents.first()
            val contactId = contactDoc.id

            // --- Create a contact request in the recipient's account ---
            val targetRequestsRef = firestore.collection("users")
                .document(contactId)
                .collection("requests")
                .document(currentUser.uid)

            val requestData = mapOf(
                "fromId" to currentUser.uid,
                "fromName" to (currentUser.displayName ?: uiState.name),
                "fromEmail" to (currentUser.email ?: ""),
                "fromPhoto" to (currentUser.photoUrl?.toString() ?: ""),
                "createdAt" to System.currentTimeMillis(),
                "status" to "pending"
            )

            targetRequestsRef.set(requestData).await()

            uiState = uiState.copy(isSaving = false)
            true to "Contact request sent!"
        } catch (e: Exception) {
            uiState = uiState.copy(isSaving = false)
            false to "Error: ${e.message}"
        }
    }

    suspend fun acceptContactRequest(fromId: String) {
        val currentUser = auth.currentUser ?: return
        val firestore = FirebaseFirestore.getInstance()

        try {
            val fromUser = firestore.collection("users").document(fromId).get().await()
            val fromName = fromUser.getString("displayName") ?: "Unknown"
            val fromEmail = fromUser.getString("email") ?: ""
            val fromPhoto = fromUser.getString("photoUrl") ?: ""

            val contactA = mapOf(
                "id" to fromId,
                "name" to fromName,
                "email" to fromEmail,
                "photoUrl" to fromPhoto,
                "createdAt" to System.currentTimeMillis()
            )
            val contactB = mapOf(
                "id" to currentUser.uid,
                "name" to (currentUser.displayName ?: "You"),
                "email" to (currentUser.email ?: ""),
                "photoUrl" to (currentUser.photoUrl?.toString() ?: ""),
                "createdAt" to System.currentTimeMillis()
            )

            firestore.collection("users").document(currentUser.uid)
                .collection("contacts").document(fromId).set(contactA, SetOptions.merge()).await()
            firestore.collection("users").document(fromId)
                .collection("contacts").document(currentUser.uid).set(contactB, SetOptions.merge()).await()

            val chatId = if (currentUser.uid < fromId) "${currentUser.uid}_$fromId" else "${fromId}_${currentUser.uid}"
            val now = System.currentTimeMillis()
            val chatData = mapOf(
                "userA" to currentUser.uid,
                "userB" to fromId,
                "participants" to listOf(currentUser.uid, fromId),
                "name" to fromName,
                "email" to fromEmail,
                "photoUrl" to fromPhoto,
                "lastMessage" to "",
                "lastMessageTime" to now,
                "unread_${currentUser.uid}" to 0,
                "unread_${fromId}" to 0,
                "createdAt" to now
            )

            firestore.collection("chats").document(chatId).set(chatData, SetOptions.merge()).await()

            firestore.collection("users").document(currentUser.uid)
                .collection("requests").document(fromId)
                .update("status", "accepted").await()

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

// ---------------------------
// UI Composable
// ---------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddContactScreen(
    navController: NavHostController,
    viewModel: AddContactViewModel = viewModel()
) {
    val state = viewModel.uiState
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    BackHandler { navController.popBackStack() }

    Scaffold(
        containerColor = BG_DARK,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BG_DARK)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(start = 4.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = "Back",
                            tint = TEXT_PRIMARY
                        )
                    }
                    Text(
                        text = "New Contact",
                        color = TEXT_PRIMARY,
                        fontFamily = Montserrat,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(DIVIDER)
                )
            }
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BG_DARK)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .navigationBarsPadding()
            ) {
                Button(
                    onClick = {
                        focus.clearFocus()
                        scope.launch {
                            val (saved, message) = viewModel.saveContact()
                            snackbar.showSnackbar(message ?: "")
                            if (saved) {
                                navController.navigate("home") {
                                    popUpTo("home") { inclusive = true }
                                }
                            }
                        }
                    },
                    enabled = state.canSave,
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BRAND_RED,
                        disabledContainerColor = BRAND_RED.copy(alpha = 0.55f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Crossfade(targetState = state.isSaving, label = "save_loading") { saving ->
                        if (saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text(
                                "Send Request",
                                fontFamily = Montserrat,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
                .imePadding(),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start
        ) {
            Spacer(modifier = Modifier.height(24.dp))
            TextField(
                value = state.name,
                onValueChange = { viewModel.onNameChange(it) },
                placeholder = { Text("Name", fontFamily = Montserrat, color = FIELD_PLACEHOLDER) },
                singleLine = true,
                keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Next),
                shape = CircleShape,
                colors = textFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
            )
            if (state.nameError != null) {
                Text(
                    text = state.nameError ?: "",
                    color = Color(0xFFFF6B6B),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, start = 8.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            TextField(
                value = state.email,
                onValueChange = { viewModel.onEmailChange(it) },
                placeholder = { Text("Email", fontFamily = Montserrat, color = FIELD_PLACEHOLDER) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Done
                ),
                shape = CircleShape,
                colors = textFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
            )
            if (state.emailError != null) {
                Text(
                    text = state.emailError ?: "",
                    color = Color(0xFFFF6B6B),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun textFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = FIELD_CONTAINER,
    unfocusedContainerColor = FIELD_CONTAINER,
    disabledContainerColor = FIELD_CONTAINER,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    cursorColor = Color.Black,
    focusedTextColor = Color.Black,
    unfocusedTextColor = Color.Black
)

@Composable
fun ContactRequestDialog(
    fromName: String,
    fromId: String,
    onAccept: suspend (String) -> Unit,
    onDecline: suspend (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(enabled = false) {}, // block touch behind dialog
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF1B1B1B))
                .padding(24.dp)
                .width(320.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    text = "New Contact Request",
                    color = Color.White,
                    fontFamily = Montserrat,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "$fromName wants to add you as a contact",
                    color = Color(0xFFE0E0E0),
                    fontFamily = Montserrat,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = {
                        scope.launch {
                            onAccept(fromId)
                            onDismiss()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BRAND_RED),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        "Accept",
                        color = Color.White,
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                }

                Button(
                    onClick = {
                        scope.launch {
                            onDecline(fromId)
                            onDismiss()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E2E2E)),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        "Decline",
                        color = Color(0xFFE0E0E0),
                        fontFamily = Montserrat,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

