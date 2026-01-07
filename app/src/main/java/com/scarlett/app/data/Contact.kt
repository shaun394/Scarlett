package com.scarlett.app.data

data class Contact(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val photoUrl: String? = null,   // ✅ Added this line
    val createdAt: Long = System.currentTimeMillis()
)
