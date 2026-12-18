package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val fullName: String = "",
    val organization: String = "",
    val preferredTargetLanguage: String = "Indonesian",
    val registrationCompleted: Boolean = false,
    val photoUrl: String? = null,
    val savedGlossary: String = "",
    val freeTokens: Int = 10,
    val dailyQuotaLimit: Int = 5,
    val lastQuotaResetDate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
