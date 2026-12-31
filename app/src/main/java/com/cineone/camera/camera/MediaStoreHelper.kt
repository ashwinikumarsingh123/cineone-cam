package com.cineone.camera.camera

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MediaStoreHelper {
    private const val FOLDER_NAME = "CineOne"
    private val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun createPhotoUri(context: Context): Uri? {
        val fileName = "CINE_${dateFormat.format(Date())}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/$FOLDER_NAME")
        }
        return context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    }

    fun createVideoUri(context: Context): Uri? {
        val fileName = "CINE_${dateFormat.format(Date())}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/$FOLDER_NAME")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
    }

    fun markVideoReady(context: Context, uri: Uri?) {
        if (uri == null) return
        try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, values, null, null)
        } catch (_: Exception) {
        }
    }

    fun deleteUriQuietly(context: Context, uri: Uri?) {
        if (uri == null) return
        try {
            context.contentResolver.delete(uri, null, null)
        } catch (_: Exception) {
        }
    }

    fun saveJpegBytes(context: Context, bytes: ByteArray): Uri? {
        val uri = createPhotoUri(context) ?: return null
        return try {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(bytes)
                stream.flush()
            }
            uri
        } catch (_: Exception) {
            deleteUriQuietly(context, uri)
            null
        }
    }

    fun getLatestMediaUri(context: Context): Uri? {
        val imageUri = queryLatest(
            context,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Images.Media.DATE_ADDED
        )
        val videoUri = queryLatest(
            context,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.DATE_ADDED
        )
        return when {
            imageUri == null -> videoUri?.first
            videoUri == null -> imageUri.first
            imageUri.second >= videoUri.second -> imageUri.first
            else -> videoUri.first
        }
    }

    private fun queryLatest(context: Context, contentUri: Uri, dateCol: String): Pair<Uri, Long>? {
        val projection = arrayOf(MediaStore.MediaColumns._ID, dateCol)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("%$FOLDER_NAME%")
        val sortOrder = "$dateCol DESC"
        return try {
            context.contentResolver.query(contentUri, projection, selection, selectionArgs, sortOrder)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                        val dateAdded = cursor.getLong(cursor.getColumnIndexOrThrow(dateCol))
                        Uri.withAppendedPath(contentUri, id.toString()) to dateAdded
                    } else null
                }
        } catch (_: Exception) {
            null
        }
    }

    fun openGallery(context: Context, uri: Uri?) {
        val intent = if (uri != null) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, if (uri.toString().contains("video")) "video/*" else "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                type = "image/*"
            }
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
