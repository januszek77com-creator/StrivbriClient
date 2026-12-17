package com.strivbri.client

/** Stan modułów (włączone/wyłączone). */
object Modules {
    @Volatile var cps = true
    @Volatile var keystrokes = true
    @Volatile var fps = true
    @Volatile var tablist = false
    @Volatile var airSwing = false
}

/**
 * Most do procesu gry. Overlay nie widzi wnętrza Minecrafta, więc dane takie jak
 * wciśnięte klawisze, lista graczy i machnięcie w powietrze musi tu wpisać
 * natywny hook (JNI) wstrzyknięty do gry. Overlay tylko je odczytuje.
 */
object GameBridge {
    const val KEY_W = 1; const val KEY_A = 2; const val KEY_S = 4
    const val KEY_D = 8; const val KEY_SPACE = 16

    @Volatile var keys = 0                              // bitmaska wciśniętych klawiszy
    @Volatile var players: List<String> = emptyList()   // lista graczy do tablisty
    /** Ustawiane przez overlay; hook w grze ma to odczytać i wymusić animację machnięcia. */
    @Volatile var airSwingRequested = false
}
