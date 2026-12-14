package com.macedonga.visor.core.skynet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAppsTest {
    private val item = "vnd.android.cursor.item/"

    // Rows as the apps are known to add them; the phone's own are read at run time, never assumed.
    private val rows = listOf(
        ChatRow(1, "${item}phone_v2", "com.google", "+359 88 111 2222"),
        ChatRow(2, "${item}vnd.com.whatsapp.profile", "com.whatsapp", "359881112222@s.whatsapp.net"),
        ChatRow(3, "${item}vnd.com.whatsapp.voip.call", "com.whatsapp", "359881112222@s.whatsapp.net"),
        ChatRow(4, "${item}vnd.com.whatsapp.video.call", "com.whatsapp", "359881112222@s.whatsapp.net"),
        ChatRow(5, "${item}vnd.com.viber.voip.viber_out_call_viber", "com.viber.voip", "+359881112222"),
        ChatRow(6, "${item}vnd.com.viber.voip.viber_number_call", "com.viber.voip", "+359881112222"),
        ChatRow(7, "${item}vnd.com.viber.voip.viber_number_message", "com.viber.voip", "+359881112222"),
        ChatRow(8, "${item}com.facebook.messenger.chat", "com.facebook.messenger", "100001234"),
        ChatRow(9, "${item}com.facebook.messenger.audiocall", "com.facebook.messenger", "100001234"),
        ChatRow(10, "${item}com.facebook.messenger.videocall", "com.facebook.messenger", "100001234"),
        ChatRow(11, "${item}vnd.org.telegram.messenger.android.profile", "org.telegram.messenger", "55512345"),
        ChatRow(12, "${item}vnd.org.telegram.messenger.android.call", "org.telegram.messenger", "55512345"),
        ChatRow(13, "${item}vnd.org.telegram.messenger.android.call.video", "org.telegram.messenger", "55512345"),
        ChatRow(14, "${item}vnd.org.thoughtcrime.securesms.contact", "org.thoughtcrime.securesms", "+359881112222"),
        ChatRow(15, "${item}vnd.org.thoughtcrime.securesms.call", "org.thoughtcrime.securesms", "+359881112222"),
    )

    @Test
    fun anAppIsKnownByItsNameInEnglishAndBulgarian() {
        assertEquals(ChatApp.VIBER, ChatApp.of("Viber"))
        assertEquals(ChatApp.VIBER, ChatApp.of("вайбър"))
        assertEquals(ChatApp.MESSENGER, ChatApp.of("Facebook Messenger"))
        assertEquals(ChatApp.MESSENGER, ChatApp.of("месинджър"))
        assertEquals(ChatApp.WHATSAPP, ChatApp.of("WhatsApp"))
        assertEquals(ChatApp.WHATSAPP, ChatApp.of("whats app"))
        assertEquals(ChatApp.TELEGRAM, ChatApp.of("телеграм"))
        assertEquals(ChatApp.SIGNAL, ChatApp.of("signal"))
        assertNull(ChatApp.of("phone"))
        assertNull(ChatApp.of(""))
    }

    @Test
    fun aRowSaysWhatItOpens() {
        assertEquals(ChatRowKind.VOICE_CALL, ChatRows.kind("${item}vnd.com.viber.voip.viber_number_call"))
        assertEquals(ChatRowKind.MESSAGE, ChatRows.kind("${item}vnd.com.viber.voip.viber_number_message"))
        assertEquals(ChatRowKind.VIDEO_CALL, ChatRows.kind("${item}vnd.com.whatsapp.video.call"))
        assertEquals(ChatRowKind.VOICE_CALL, ChatRows.kind("${item}com.facebook.messenger.audiocall"))
        assertEquals(ChatRowKind.VIDEO_CALL, ChatRows.kind("${item}com.facebook.messenger.videocall"))
        assertEquals(ChatRowKind.MESSAGE, ChatRows.kind("${item}com.facebook.messenger.chat"))
        assertEquals(ChatRowKind.MESSAGE, ChatRows.kind("${item}vnd.org.telegram.messenger.android.profile"))
        assertEquals(ChatRowKind.VIDEO_CALL, ChatRows.kind("${item}vnd.org.telegram.messenger.android.call.video"))
        assertNull(ChatRows.kind("${item}phone_v2"))
    }

    @Test
    fun theVoiceCallOfEachAppIsFound() {
        assertEquals(3L, ChatRows.pick(ChatApp.WHATSAPP, ChatRowKind.VOICE_CALL, rows, "")?.id)
        assertEquals(9L, ChatRows.pick(ChatApp.MESSENGER, ChatRowKind.VOICE_CALL, rows, "")?.id)
        assertEquals(12L, ChatRows.pick(ChatApp.TELEGRAM, ChatRowKind.VOICE_CALL, rows, "")?.id)
        assertEquals(15L, ChatRows.pick(ChatApp.SIGNAL, ChatRowKind.VOICE_CALL, rows, "")?.id)
    }

    @Test
    fun aFreeViberCallComesBeforeViberOut() {
        assertEquals(6L, ChatRows.pick(ChatApp.VIBER, ChatRowKind.VOICE_CALL, rows, "0881112222")?.id)
        val onlyOut = rows.filter { it.id != 6L }
        assertEquals(5L, ChatRows.pick(ChatApp.VIBER, ChatRowKind.VOICE_CALL, onlyOut, "")?.id)
    }

    @Test
    fun theChatOfEachAppIsFound() {
        assertEquals(7L, ChatRows.pick(ChatApp.VIBER, ChatRowKind.MESSAGE, rows, "")?.id)
        assertEquals(8L, ChatRows.pick(ChatApp.MESSENGER, ChatRowKind.MESSAGE, rows, "")?.id)
        assertEquals(2L, ChatRows.pick(ChatApp.WHATSAPP, ChatRowKind.MESSAGE, rows, "")?.id)
        assertEquals(11L, ChatRows.pick(ChatApp.TELEGRAM, ChatRowKind.MESSAGE, rows, "")?.id)
        assertEquals(14L, ChatRows.pick(ChatApp.SIGNAL, ChatRowKind.MESSAGE, rows, "")?.id)
    }

    @Test
    fun theRowForTheNumberAskedWins() {
        val two = listOf(
            ChatRow(20, "${item}vnd.com.viber.voip.viber_number_call", "com.viber.voip", "+359881112222"),
            ChatRow(21, "${item}vnd.com.viber.voip.viber_number_call", "com.viber.voip", "+359 89 333 4444"),
        )
        assertEquals(21L, ChatRows.pick(ChatApp.VIBER, ChatRowKind.VOICE_CALL, two, "089 333 4444")?.id)
        assertEquals(20L, ChatRows.pick(ChatApp.VIBER, ChatRowKind.VOICE_CALL, two, "")?.id)
    }

    @Test
    fun aContactWithoutTheAppHasNoRow() {
        val plain = rows.filter { it.id <= 4 }
        assertNull(ChatRows.pick(ChatApp.VIBER, ChatRowKind.VOICE_CALL, plain, ""))
        assertEquals("none", ChatRows.seen(ChatApp.VIBER, plain))
        assertEquals("vnd.com.viber.voip.viber_out_call_viber, vnd.com.viber.voip.viber_number_call, vnd.com.viber.voip.viber_number_message", ChatRows.seen(ChatApp.VIBER, rows))
    }

    @Test
    fun whatsAppRowsAreNotMessengers() {
        assertFalse(ChatApp.MESSENGER.owns("${item}vnd.com.whatsapp.profile", "com.whatsapp"))
        assertTrue(ChatApp.MESSENGER.owns("${item}com.facebook.messenger.chat", "com.facebook.messenger"))
        // Telegram's package has "messenger" in it.
        assertFalse(ChatApp.MESSENGER.owns("${item}vnd.org.telegram.messenger.android.call", "org.telegram.messenger"))
    }

    private val chats = listOf(
        ChatTarget("Иван Петров", "Viber", "com.viber.voip", false, 1),
        ChatTarget("Ivan Petrov", "WhatsApp", "com.whatsapp", false, 2),
        ChatTarget("Иван и Мария", "Viber", "com.viber.voip", true, 3),
        ChatTarget("Maria ❤️", "Messenger", "com.facebook.orca", false, 4),
        ChatTarget("Georgi Dimitrov", "Telegram", "org.telegram.messenger", false, 5),
        ChatTarget("Мама", "Messages", "com.samsung.android.messaging", false, 6),
    )

    private fun one(to: String, app: String) = (ChatTargets.find(to, app, chats) as? ChatTargets.Found.One)?.target?.ref

    @Test
    fun anAppIsKnownByItsPackageOrItsName() {
        assertTrue(ChatApp.VIBER.runs("com.viber.voip", "Viber"))
        assertTrue(ChatApp.MESSENGER.runs("com.facebook.orca", "Messenger"))
        assertTrue(ChatApp.SIGNAL.runs("org.thoughtcrime.securesms", "Signal"))
        assertFalse(ChatApp.MESSENGER.runs("org.telegram.messenger", "Telegram"))
        assertFalse(ChatApp.MESSENGER.runs("com.samsung.android.messaging", "Messages"))
        assertTrue(ChatTargets.inApp("вайбър", "Viber", "com.viber.voip"))
        assertTrue(ChatTargets.inApp("", "Viber", "com.viber.voip"))
        // An app that is none of the known ones goes by its name on the phone.
        assertTrue(ChatTargets.inApp("slack", "Slack", "com.Slack"))
        assertFalse(ChatTargets.inApp("slack", "Viber", "com.viber.voip"))
    }

    @Test
    fun aConversationIsFoundAcrossAlphabetsInTheAppSaid() {
        assertEquals(1, one("Ivan Petrov", "viber"))
        assertEquals(2, one("Иван Петров", "WhatsApp"))
        assertEquals(4, one("Мария", "месинджър"))
        assertEquals(5, one("Георги", "telegram"))
        assertEquals(5, one("Georgi", ""))
    }

    @Test
    fun aPersonComesBeforeAGroupNamedAfterThem() {
        assertEquals(1, one("Иван", "viber"))
        assertEquals(3, one("Иван и Мария", "viber"))
    }

    @Test
    fun twoThatFitAreAskedAbout() {
        val found = ChatTargets.find("Ivan Petrov", "", chats)
        assertTrue(found is ChatTargets.Found.Ask)
        found as ChatTargets.Found.Ask
        assertFalse(found.bySound)
        assertEquals(listOf(1, 2), found.targets.map { it.ref })
    }

    @Test
    fun aNameThatOnlySoundsAlikeIsNeverWrittenTo() {
        val found = ChatTargets.find("George", "telegram", chats)
        assertTrue(found is ChatTargets.Found.Ask)
        assertTrue((found as ChatTargets.Found.Ask).bySound)
        assertEquals(listOf(5), found.targets.map { it.ref })
    }

    @Test
    fun noOneIsFoundInAnotherAppOrByAnotherName() {
        assertEquals(ChatTargets.Found.None, ChatTargets.find("Georgi", "viber", chats))
        assertEquals(ChatTargets.Found.None, ChatTargets.find("Petar", "", chats))
        assertEquals(ChatTargets.Found.None, ChatTargets.find("", "viber", chats))
    }
}
