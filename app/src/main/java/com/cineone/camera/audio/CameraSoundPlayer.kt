package com.cineone.camera.audio

import android.content.Context
import android.media.AudioManager
import android.media.MediaActionSound
import android.view.SoundEffectConstants
import android.view.View

class CameraSoundPlayer(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mediaActionSound = MediaActionSound().apply {
        load(MediaActionSound.SHUTTER_CLICK)
        load(MediaActionSound.START_VIDEO_RECORDING)
        load(MediaActionSound.STOP_VIDEO_RECORDING)
    }

    private fun isAudioAllowed(): Boolean {
        return audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    fun playShutterClick() {
        if (isAudioAllowed()) {
            mediaActionSound.play(MediaActionSound.SHUTTER_CLICK)
        }
    }

    fun playStartRecording() {
        if (isAudioAllowed()) {
            mediaActionSound.play(MediaActionSound.START_VIDEO_RECORDING)
        }
    }

    fun playStopRecording() {
        if (isAudioAllowed()) {
            mediaActionSound.play(MediaActionSound.STOP_VIDEO_RECORDING)
        }
    }

    fun playUiClick(view: View) {
        if (isAudioAllowed()) {
            view.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }

    fun release() {
        mediaActionSound.release()
    }
}
