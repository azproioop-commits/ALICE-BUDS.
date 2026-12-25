package ru.alicebuds

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/** Registers ALICE BUDS as a selectable Android digital assistant. */
class AliceVoiceInteractionService : VoiceInteractionService()

class AliceVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle): VoiceInteractionSession =
        AliceVoiceInteractionSession(this)
}

class AliceVoiceInteractionSession(service: AliceVoiceInteractionSessionService) :
    VoiceInteractionSession(service) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_ASSISTANT_LAUNCH, true)
        }
        startAssistantActivity(launch)
        hide()
    }
}
