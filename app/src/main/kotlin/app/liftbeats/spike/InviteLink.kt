package app.liftbeats.spike

import android.net.Uri
import app.liftbeats.link.Invite

/**
 * Invite links. The secret sits after the '#', a part of a web address that browsers never send to
 * the website, so the page that catches the link on phones without the app does not receive it.
 */
object InviteLink {
    const val HOST = "tapssebas.github.io"
    const val PATH = "/lift-beats/join/"

    fun of(invite: Invite) = "https://$HOST$PATH#${invite.encode()}"

    fun parse(uri: Uri?): Invite? = when {
        uri == null || !uri.isHierarchical -> null
        uri.scheme == "https" && uri.host.equals(HOST, ignoreCase = true) -> uri.fragment
        // Used by the button on the web page.
        uri.scheme == "liftbeats" && uri.host == "join" -> uri.getQueryParameter("i")
        else -> null
    }?.let(Invite::decode)
}
