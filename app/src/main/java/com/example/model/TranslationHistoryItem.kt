package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class TranslationHistoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fileName: String = "",
    val sourceLanguage: String = "",
    val targetLanguage: String = "",
    val pageCount: Int = 1,
    val translatedPageRange: String = "",
    val translatedText: String = "",
    val preservedNouns: List<String> = emptyList(),
    val favorite: Boolean = false,
    val createdAt: Timestamp? = null
)
