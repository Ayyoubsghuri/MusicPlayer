package com.aurora.player.data

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import java.io.File

/**
 * Removing songs from the phone.
 * Android 11+: moves them to the system trash (restorable ~30 days) after Android's own confirmation.
 * Android 10: asks permission per file. Android 9 and older: deletes directly.
 */
object SongDeleter {
    sealed interface Result {
        /** Show this system dialog; on OK the songs are gone. */
        data class NeedsConfirmation(val sender: IntentSender, val songs: List<Song>) : Result
        data class Done(val count: Int) : Result
        data object Failed : Result
    }

    fun request(context: Context, songs: List<Song>): Result {
        if (songs.isEmpty()) return Result.Done(0)
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= 30) {
            return runCatching {
                val pi = MediaStore.createTrashRequest(resolver, songs.map { it.uri }, true)
                Result.NeedsConfirmation(pi.intentSender, songs)
            }.getOrDefault(Result.Failed)
        }
        var deleted = 0
        for (song in songs) {
            try {
                if (resolver.delete(song.uri, null, null) > 0) deleted++
                else if (song.path?.let { File(it).delete() } == true) deleted++
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException) {
                    // Android 10 can only ask for one file at a time
                    return Result.NeedsConfirmation(e.userAction.actionIntent.intentSender, listOf(song))
                }
            }
        }
        return if (deleted > 0) Result.Done(deleted) else Result.Failed
    }

    /** Android 10 after the user allowed it: actually delete. */
    fun finishAfterConfirmation(context: Context, songs: List<Song>): Int {
        if (Build.VERSION.SDK_INT >= 30) return songs.size // trash request already applied
        return songs.count { runCatching { context.contentResolver.delete(it.uri, null, null) > 0 }.getOrDefault(false) }
    }
}
