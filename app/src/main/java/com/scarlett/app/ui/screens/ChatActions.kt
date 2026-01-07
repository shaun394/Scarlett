package com.scarlett.app.ui.screens

import androidx.navigation.NavHostController
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Deletes contact records for both users and removes the entire chat thread
 * (all messages + the chat document), then navigates back to Home.
 */
suspend fun deleteContactAndChat(
    myUid: String,
    otherUid: String,
    chatDocRef: DocumentReference,
    navController: NavHostController
) {
    val db = FirebaseFirestore.getInstance()

    // remove contact from both sides
    db.collection("users").document(myUid)
        .collection("contacts").document(otherUid).delete().await()

    db.collection("users").document(otherUid)
        .collection("contacts").document(myUid).delete().await()

// delete all messages in the chat (no cascade delete in Firestore)
    val messages = chatDocRef.collection("messages").get().await()

// If no messages exist, skip the loop entirely
    if (!messages.isEmpty) {
        for (doc in messages.documents) {
            doc.reference.delete().await()
        }
    }

    // delete the chat doc itself
    chatDocRef.delete().await()

    // go back to Home
    navController.navigate("home") {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
    }
}

/** Helper to get the canonical chatId and reference for a pair of UIDs. */
fun chatRefFor(db: FirebaseFirestore, uidA: String, uidB: String): DocumentReference {
    val chatId = if (uidA < uidB) "${uidA}_${uidB}" else "${uidB}_${uidA}"
    return db.collection("chats").document(chatId)
}
