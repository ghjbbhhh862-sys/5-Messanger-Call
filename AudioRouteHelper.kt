package com.controller.multimessenger

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

class AudioRouteHelper(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** ইউজারের পছন্দ: true = লাউডস্পিকার, false = ইয়ারপিস */
    var isSpeakerOn = true
        private set

    /** কল শুরুর আগে: কমিউনিকেশন মোড + স্পিকার রাউট + ভলিউম ম্যাক্স */
    fun enterCallMode() {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applyRoute()
        maximizeVolume()
    }

    fun toggleSpeaker(): Boolean {
        isSpeakerOn = !isSpeakerOn
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applyRoute()
        return isSpeakerOn
    }

    private fun applyRoute() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wantedType = if (isSpeakerOn) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == wantedType }
            if (device != null) audioManager.setCommunicationDevice(device)
            else audioManager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = isSpeakerOn
        }
    }

    /** কলের স্ট্রিম (WebRTC যা ব্যবহার করে) ও মিউজিক স্ট্রিম দুটোই ম্যাক্সে */
    fun maximizeVolume() {
        for (stream in intArrayOf(AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_MUSIC)) {
            try {
                audioManager.setStreamVolume(stream, audioManager.getStreamMaxVolume(stream), 0)
            } catch (_: SecurityException) {
                // DND মোডে কিছু ডিভাইস অনুমতি দেয় না
            }
        }
    }

    /** ভলিউম এক ধাপ বাড়ায়/কমায়, নতুন শতাংশ ফেরত দেয় */
    fun stepVolume(up: Boolean): Int {
        val stream = AudioManager.STREAM_VOICE_CALL
        val max = audioManager.getStreamMaxVolume(stream)
        val min = audioManager.getStreamMinVolume(stream)
        val cur = audioManager.getStreamVolume(stream)
        val next = (if (up) cur + 1 else cur - 1).coerceIn(min, max)
        try {
            audioManager.setStreamVolume(stream, next, 0)
        } catch (_: SecurityException) {
        }
        return volumePercent()
    }

    fun volumePercent(): Int {
        val stream = AudioManager.STREAM_VOICE_CALL
        val max = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
        return audioManager.getStreamVolume(stream) * 100 / max
    }

    fun resetAudio() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = false
        }
        audioManager.mode = AudioManager.MODE_NORMAL
    }
}
