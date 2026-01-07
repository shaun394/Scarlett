package com.scarlett.app.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

object UserRepository {
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    private fun uid(): String? = auth.currentUser?.uid

    suspend fun getUserDisplayName(): String {
        val id = uid() ?: return "Unknown User"
        val doc = db.collection("users").document(id).get().await()
        return doc.getString("displayName")
            ?: (auth.currentUser?.displayName ?: "Unknown User")
    }

    suspend fun updateUserDisplayName(newName: String) {
        val id = uid() ?: return
        db.collection("users").document(id).set(
            mapOf("displayName" to newName),
            com.google.firebase.firestore.SetOptions.merge()
        ).await()
    }

    suspend fun getUserEmail(): String {
        return auth.currentUser?.email ?: "No email"
    }

    suspend fun getUserPhoto(): String? {
        return auth.currentUser?.photoUrl?.toString()
    }

    suspend fun createUserDocIfMissing() {
        val id = uid() ?: return
        val user = auth.currentUser ?: return
        val docRef = db.collection("users").document(id)
        val snapshot = docRef.get().await()
        if (!snapshot.exists()) {
            val data = hashMapOf(
                "displayName" to (user.displayName ?: ""),
                "email" to (user.email ?: ""),
                "photoUrl" to user.photoUrl?.toString(),
                "joinedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
                "profileComplete" to false
            )
            docRef.set(data).await()
        }
    }
}
