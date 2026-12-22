package com.ejemplo.laptimer.util

internal object UpdateVersion {
    fun isNewer(currentVersion: String, remoteVersion: String): Boolean {
        val current = currentVersion.removePrefix("v").trim().split(".").mapNotNull { it.toIntOrNull() }
        val remote = remoteVersion.removePrefix("v").trim().split(".").mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(current.size, remote.size)) {
            val localPart = current.getOrElse(i) { 0 }
            val remotePart = remote.getOrElse(i) { 0 }
            if (remotePart != localPart) return remotePart > localPart
        }
        return false
    }
}