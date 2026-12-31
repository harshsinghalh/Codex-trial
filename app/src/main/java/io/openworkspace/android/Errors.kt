package io.openworkspace.android

import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import java.io.IOException

fun message(e: Exception): String = when (e) {
    is BadAddress, is InvalidReturn, is ConsentDenied, is NotReady, is WrongServer, is InvalidReply -> e.message.orEmpty()
    is java.time.format.DateTimeParseException -> "Enter a valid date in YYYY-MM-DD format."
    is SessionLost -> "Your session has ended. Sign in again."
    is DecisionNeeded -> "A workspace owner must approve this request. Retry after approval."
    is Failure -> when (e.status) {
        400 -> "The workspace rejected the input. Check the details."
        401 -> "This sign-in is no longer valid. Sign in again."
        403 -> "You don’t have permission for this action."
        404 -> "This item is unavailable or you no longer have access."
        409 -> "This item changed. Refresh before trying again."
        422 -> "Check the information you entered and try again."
        413 -> "The file exceeds the server’s upload limit."
        429 -> "Too many requests. Try again in a minute."
        in 500..599 -> "The workspace is having trouble. Try again shortly."
        0 -> "The server response was too large. Narrow your search or filter the list."
        else -> "Unexpected server response (${e.status}). Check the workspace address."
    }
    is javax.net.ssl.SSLException -> "Couldn’t verify the server certificate. Check the address and contact your administrator."
    is java.io.FileNotFoundException, is SecurityException -> "File or secure storage access failed. Try selecting the file again."
    is IOException -> "Couldn’t reach the workspace. Check your connection and try again."
    else -> "Couldn’t complete this action. Check the server version and retry."
}
