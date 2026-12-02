package com.example.videoreminder

data class FileItem(
    val id: Int,
    val filename: String,
    val sizeBytes: Long,
    val fileType: String,
    val expiresAt: String?,
    val isOwner: Boolean,
    val canEdit: Boolean
)

data class AccessUser(
    val userId: Int,
    val email: String
)