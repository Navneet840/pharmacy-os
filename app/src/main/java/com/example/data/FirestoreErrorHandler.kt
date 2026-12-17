package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import org.json.JSONObject

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE
}

fun handleFirestoreError(
    exception: Exception,
    operationType: OperationType,
    path: String?
): Exception {
    val currentUser = try {
        Firebase.auth.currentUser
    } catch (_: Exception) {
        null
    }

    val jsonString = try {
        JSONObject().apply {
            put("error", exception.message ?: "Unknown Firestore error")
            put("operationType", operationType.name.lowercase())
            put("path", path ?: JSONObject.NULL)
            put("userId", currentUser?.uid ?: JSONObject.NULL)
            put("email", currentUser?.email ?: JSONObject.NULL)
        }.toString()
    } catch (_: Exception) {
        "{\"error\":\"${exception.message}\",\"operationType\":\"${operationType.name.lowercase()}\",\"path\":\"$path\"}"
    }

    Log.e("FirestoreError", "Firestore Error ($operationType at $path): $jsonString", exception)
    return Exception("Firestore Error: $jsonString", exception)
}
