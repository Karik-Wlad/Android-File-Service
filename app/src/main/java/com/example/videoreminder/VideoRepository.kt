package com.example.videoreminder

import android.content.Context
import android.provider.MediaStore

fun getVideos(context: Context): List<VideoItem> {
    val videos = mutableListOf<VideoItem>()

    val columns = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DATA,
        MediaStore.Video.Media.DURATION
    )

    val cursor = context.contentResolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        columns,
        null,
        null,
        null
    )

    cursor?.use {
        val idCol = it.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        val nameCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
        val pathCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
        val durCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

        while (it.moveToNext()) {
            videos.add(
                VideoItem(
                    id = it.getLong(idCol),
                    title = it.getString(nameCol),
                    path = it.getString(pathCol),
                    duration = it.getLong(durCol)
                )
            )
        }
    }

    return videos
}