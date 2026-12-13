package com.nodex.gameportplayer

import org.libsdl.app.SDLActivity

class MainActivity : SDLActivity() {
    override fun getLibraries(): Array<String> =
        arrayOf("SDL2", "gameport-native", "main")
}
